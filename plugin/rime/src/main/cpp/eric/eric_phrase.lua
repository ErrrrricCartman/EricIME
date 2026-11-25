-- Eric输入法 v0.3：快捷短语（dz 出地址、yx 出邮箱，支持多行）
--
-- 数据由 Eric输入法 设置页「快捷短语」写到用户目录的 eric_phrases.txt：
--   第一行：# eric_phrases <版本号>
--   之后每行：全拼编码<Tab>9 键编码<Tab>文字（\n 表示换行，\\ 表示反斜杠）
-- 每隔 RELOAD_SECONDS 秒看一眼第一行的版本号，变了就重新读，所以改完不用重新部署。
-- 输入的编码和短语编码完全一样时出候选，排在最前面（quality 很高）。
-- 文字里可以写动态变量：{日期} 2026-11-25、{时间} 14:30、{星期} 星期三、{年} {月} {日}。

local FILE = "eric_phrases.txt"
local RELOAD_SECONDS = 2

local function path()
  local dir = rime_api and rime_api.get_user_data_dir and rime_api.get_user_data_dir() or "."
  return dir .. "/" .. FILE
end

local function unescape(s)
  return (s:gsub("\\(.)", function(c)
    if c == "n" then return "\n" end
    return c
  end))
end

local function read_stamp()
  local f = io.open(path(), "r")
  if not f then return nil end
  local first = f:read("*l")
  f:close()
  return first
end

local function reload(env)
  env.map = {}
  local f = io.open(path(), "r")
  if not f then env.stamp = nil; return end
  env.stamp = f:read("*l")
  for line in f:lines() do
    local pinyin, digits, text = line:match("^([^\t]*)\t([^\t]*)\t(.+)$")
    if pinyin then
      local key = env.t9 and digits or pinyin
      if key ~= "" then
        local list = env.map[key]
        if not list then list = {}; env.map[key] = list end
        list[#list + 1] = unescape(text)
      end
    end
  end
  f:close()
end

local weekdays = { "日", "一", "二", "三", "四", "五", "六" }

local function expand(text)
  if not text:find("{", 1, true) then return text end
  local t = os.time()
  local vars = {
    ["日期"] = os.date("%Y-%m-%d", t),
    ["时间"] = os.date("%H:%M", t),
    ["星期"] = "星期" .. weekdays[tonumber(os.date("%w", t)) + 1],
    ["年"] = os.date("%Y", t),
    ["月"] = tostring(tonumber(os.date("%m", t))),
    ["日"] = tostring(tonumber(os.date("%d", t))),
  }
  return (text:gsub("{([^{}]+)}", function(k) return vars[k] end))
end

local M = {}

function M.init(env)
  env.t9 = env.engine.schema.schema_id == "t9"
  env.checked = 0
  reload(env)
end

function M.func(input, seg, env)
  local now = os.time()
  if now - env.checked >= RELOAD_SECONDS then
    env.checked = now
    if read_stamp() ~= env.stamp then reload(env) end
  end
  local code = input:lower():gsub("'", "")
  local list = env.map[code]
  if not list then return end
  for _, text in ipairs(list) do
    local cand = Candidate("eric_phrase", seg.start, seg._end, expand(text), "")
    cand.quality = 999
    yield(cand)
  end
end

return M
