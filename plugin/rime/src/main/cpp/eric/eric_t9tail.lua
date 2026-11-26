-- Eric输入法 v1.0：9 键最后一个音节只按了声母时，补出整词（926943646 → 验证码）
--
-- 雾凇 9 键方案里，最后一个数字（如 6）本身也是完整音节（o / m / n），
-- Rime 的切音会优先用完整音节，不再把它当成「码」的声母，于是打不出「验证码」。
-- 这个翻译器在输入是 5 位以上纯数字时，把输入后面分别补上一个常见的韵母首字母
-- （a/e/i/o/u 和 zh ch sh 的 h、ng 的 n、ü 的 v 对应的数字 2 3 4 6 8），
-- 用方案自己的翻译器查一遍，只取「覆盖整段输入、不是造句」的词条，作为候选放回来。

local EXTRA = { "2", "3", "4", "6", "8" }
local PER_QUERY = 5      -- 每次查询最多取几个
local MAX_TOTAL = 8      -- 一共最多补几个

local M = {}

function M.init(env)
  local ok, tr = pcall(function()
    return Component.Translator(env.engine, "", "script_translator@translator")
  end)
  if ok then env.tr = tr else log.warning("eric_t9tail: " .. tostring(tr)) end
end

function M.func(input, seg, env)
  if not env.tr then return end
  if #input < 5 or not input:match("^[2-9]+$") then return end
  local seen = {}
  local total = 0
  for _, x in ipairs(EXTRA) do
    local q = input .. x
    local ok, t = pcall(function()
      local s = Segment(seg.start, seg.start + #q)
      s.tags = seg.tags  -- 脚本翻译器只处理带 abc 标签的段
      return env.tr:query(q, s)
    end)
    if ok and t then
      local n = 0
      for cand in t:iter() do
        n = n + 1
        if n > PER_QUERY then break end
        if cand._end - cand._start == #q and cand.type ~= "sentence" and not seen[cand.text] then
          seen[cand.text] = true
          local c = Candidate("eric_t9tail", seg.start, seg._end, cand.text, cand.comment)
          c.quality = cand.quality
          yield(c)
          total = total + 1
          if total >= MAX_TOTAL then return end
        end
      end
    end
  end
end

return M
