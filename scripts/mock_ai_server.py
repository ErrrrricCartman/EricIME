"""
Eric输入法：本地模拟的 AI 服务器（测试用，不联网）

同时模拟两种接口，都是流式（SSE）返回：
  - Gemini： POST /v1beta/models/<model>:streamGenerateContent?alt=sse   （Key 在 x-goog-api-key）
  - OpenAI 兼容（百炼）：POST /chat/completions                          （Key 在 Authorization: Bearer）

用 Key 控制返回什么，方便测免费 / 付费切换：
  free-ok   正常返回                      paid-ok   正常返回
  free-day  429，QuotaFailure PerDay      free-min  429，QuotaFailure PerMinute
  free-busy 429，没有 QuotaFailure        bad       403
  mid-err   先返回一半，然后在流里发 error
模型名是 no-think 时，带 thinkingConfig 会返回 400（测去掉思考参数后重发）。

用法：
  python scripts/mock_ai_server.py            # 监听 127.0.0.1:8765
  adb reverse tcp:8765 tcp:8765               # 手机 / 模拟器上就能访问 http://127.0.0.1:8765
然后在 设置 → AI 与语音 里把 API 地址改成 http://127.0.0.1:8765
"""
import json
import re
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8765

VOICE = {"transcript": "嗯那个明天下午三点半开会，不要迟到啊", "cleaned": "明天下午 3:30 开会，不要迟到。"}

TRANSLATE = {
    "今天吃晚饭了吗": {"English": "Did you have dinner today?", "Japanese": "今日は晩ご飯を食べましたか？",
                  "Spanish": "¿Cenaste hoy?", "French": "As-tu dîné aujourd'hui ?", "Italian": "Hai cenato oggi?"},
    "明天见": {"English": "See you tomorrow!", "Japanese": "また明日！", "Spanish": "¡Hasta mañana!",
            "French": "À demain !", "Italian": "A domani!"},
}


def reply_for(system: str, user: str, has_audio: bool) -> str:
    if has_audio:
        return json.dumps(VOICE, ensure_ascii=False)
    if "只回复 OK" in system:
        return "OK"
    m = re.search(r"翻译成(\S+?)，", system)
    if m:
        target = m.group(1)
        text = user.strip()
        lang = {"English": "English", "Japanese": "Japanese", "Spanish": "Spanish",
                "French": "French", "Italian": "Italian", "简体中文": "Chinese"}.get(target, target)
        if lang == "Chinese":
            return "（中文译文）" + text
        return TRANSLATE.get(text.rstrip("？?"), {}).get(lang, f"[{lang}] {text}")
    ins = re.search(r"指令：(.*?)\n\n文字：\n(.*)", user, re.S)
    if ins:
        instruction, text = ins.group(1), ins.group(2)
        if "简短" in instruction:
            return text[: max(4, len(text) // 2)] + "（已精简）"
        if "客气" in instruction:
            return "您好，" + text + "，麻烦您了，谢谢！"
        if "英文" in instruction:
            return "This is the English version of: " + text
        if "婉拒" in instruction:
            return "谢谢邀请，不过这次我实在抽不开身，下次一定！"
        if "续写" in instruction:
            return "期待你的回复。"
        return f"（{instruction[:8]}…）" + text
    return "mock: " + user[:40]


def chunks(s: str, n: int = 4):
    for i in range(0, len(s), n):
        yield s[i:i + n]


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        sys.stderr.write("%s %s\n" % (self.command, self.path))

    def send_json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def start_sse(self):
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.end_headers()

    def event(self, obj):
        data = obj if isinstance(obj, str) else json.dumps(obj, ensure_ascii=False)
        self.wfile.write(("data: " + data + "\n\n").encode())
        self.wfile.flush()

    def quota_error(self, kind):
        details = []
        if kind:
            details.append({"@type": "type.googleapis.com/google.rpc.QuotaFailure",
                            "violations": [{"quotaId": f"GenerateRequests{kind}PerProjectPerModel-FreeTier"}]})
        self.send_json(429, {"error": {"code": 429, "message": "Resource exhausted", "status": "RESOURCE_EXHAUSTED",
                                       "details": details}})

    def do_POST(self):
        n = int(self.headers.get("Content-Length", "0"))
        req = json.loads(self.rfile.read(n) or b"{}")
        if "streamGenerateContent" in self.path:
            return self.gemini(req)
        if self.path.endswith("/chat/completions"):
            return self.openai(req)
        self.send_json(404, {"error": {"message": "not found"}})

    def key_behavior(self, key):
        if key == "bad":
            self.send_json(403, {"error": {"code": 403, "message": "API key not valid"}})
            return True
        if key == "free-day":
            self.quota_error("PerDay"); return True
        if key == "free-min":
            self.quota_error("PerMinute"); return True
        if key == "free-busy":
            self.quota_error(None); return True
        return False

    def gemini(self, req):
        key = self.headers.get("x-goog-api-key", "")
        model = self.path.split("/models/")[1].split(":")[0]
        if self.key_behavior(key):
            return
        gen = req.get("generationConfig", {})
        if model == "no-think" and "thinkingConfig" in gen:
            return self.send_json(400, {"error": {"code": 400, "message": "thinkingLevel is not supported for this model"}})
        system = "".join(p.get("text", "") for p in req.get("systemInstruction", {}).get("parts", []))
        parts = req["contents"][0]["parts"]
        user = "".join(p.get("text", "") for p in parts)
        audio = any("inlineData" in p for p in parts)
        text = reply_for(system, user, audio)
        self.start_sse()
        sent = ""
        for i, c in enumerate(chunks(text)):
            if key == "mid-err" and i == 3:
                self.event({"error": {"code": 500, "message": "Internal error during streaming"}})
                return
            sent += c
            self.event({"candidates": [{"content": {"parts": [{"text": c}], "role": "model"}}]})
            time.sleep(0.08)
        self.event({"candidates": [{"content": {"parts": [{"text": ""}]}, "finishReason": "STOP"}],
                    "usageMetadata": {"promptTokenCount": 120 + (800 if audio else 0),
                                      "candidatesTokenCount": len(text), "thoughtsTokenCount": 30}})

    def openai(self, req):
        auth = self.headers.get("Authorization", "")
        key = auth.removeprefix("Bearer ").strip()
        if key == "bad":
            return self.send_json(401, {"error": {"message": "Incorrect API key provided"}})
        system = req["messages"][0]["content"]
        content = req["messages"][1]["content"]
        audio = isinstance(content, list) and any(p.get("type") == "input_audio" for p in content)
        user = content if isinstance(content, str) else "".join(p.get("text", "") for p in content if p.get("type") == "text")
        text = reply_for(system, user, audio)
        self.start_sse()
        for c in chunks(text):
            self.event({"choices": [{"index": 0, "delta": {"content": c}}]})
            time.sleep(0.08)
        self.event({"choices": [], "usage": {"prompt_tokens": 100, "completion_tokens": len(text)}})
        self.event("[DONE]")


if __name__ == "__main__":
    print(f"mock AI server on http://127.0.0.1:{PORT}")
    ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
