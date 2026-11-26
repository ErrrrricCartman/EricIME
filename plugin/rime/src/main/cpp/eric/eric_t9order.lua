-- Eric输入法 v1.1：9 键第一个候选和左侧拼音栏的第一项保持一致
--
-- 键盘左侧拼音栏：先列能吃掉多位数字的音节（38 → du、fu），最后是这个键上的字母（d、e、f），
-- 并把第一个候选对应的那一项挪到最前面；预编辑也按第一个候选显示拼音。
-- 问题出在第一个候选只是单个字母的音节或简拼时：只按一个 3，Rime 优先出「饿」（e 是完整音节），
-- 但按键面顺序用户期望先出 d（的、地、得）。这个过滤器在这种情况下调整顺序：
--   第一个候选的音节能吃掉两位以上数字 → 不调整
--   否则 → 有多字母音节的候选时，排最前的那个音节优先；都没有时，键面第一个字母（3 → d）优先，
--           把首个音节是它的候选提到前面（相对顺序不变）
-- 置顶 / 自定义短语（quality ≥ 50）始终留在最前；没有拼音注释的候选（如 Emoji）跟着前一个走。
-- Rime 有完整音节可用时不出简拼的字（只按 3 时只有 e 的字，没有 d 的），这时把这一位换成字母
-- 再查一次（3 → d），查到的字排在最前面。

local SCAN = 150
local PINNED_QUALITY = 50

local digit_of = {}
local first_letter = {}
do
  local groups = { "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz" }
  for i, g in ipairs(groups) do
    local d = tostring(i + 1)
    first_letter[d] = g:sub(1, 1)
    for c in g:gmatch(".") do digit_of[c] = d end
  end
end

local function to_digits(s)
  return (s:gsub("[a-z]", function(c) return digit_of[c] or c end))
end

local function syllables(comment)
  if not comment or comment == "" then return nil end
  local out = {}
  for p in comment:gmatch("[^%s']+") do
    if p:find("[^a-z]") then return nil end
    out[#out + 1] = p
  end
  if #out == 0 then return nil end
  return out
end

-- 候选在左侧拼音栏对应的选项：多字母音节，或者首字母
local function option_of(cand, k, run)
  local syl = syllables(cand.comment)
  if not syl then return nil end
  local s = syl[k + 1]
  if not s then return nil end
  if #s >= 2 and run:sub(1, #s) == to_digits(s) then return s end
  local c = s:sub(1, 1)
  if digit_of[c] == run:sub(1, 1) then return c end
  return nil
end

local EXTRA_MAX = 40

local M = {}

function M.init(env)
  local ok, tr = pcall(function()
    return Component.Translator(env.engine, "", "script_translator@translator")
  end)
  if ok then env.tr = tr else log.warning("eric_t9order: " .. tostring(tr)) end
end

-- 把当前段第一串数字的第一位换成字母再查（位数不变，候选的起止位置可以直接用）
local function query_letter(env, ctx, start, letter)
  if not env.tr then return {} end
  local code = ctx.input:sub(start + 1)
  local resolved = code:match("^[a-z']*")
  local pos = #resolved + 1
  local q = code:sub(1, pos - 1) .. letter .. code:sub(pos + 1)
  local out = {}
  local ok, err = pcall(function()
    local seg = Segment(start, start + #q)
    local back = ctx.composition:back()
    if back then seg.tags = back.tags end
    local t = env.tr:query(q, seg)
    if not t then return end
    for c in t:iter() do
      local nc = Candidate("eric_t9order", c._start, c._end, c.text, c.comment)
      nc.quality = c.quality
      out[#out + 1] = nc
      if #out >= EXTRA_MAX then break end
    end
  end)
  if not ok then log.warning("eric_t9order: " .. tostring(err)) end
  return out
end

function M.func(input, env)
  local ctx = env.engine.context
  local k, run = nil, nil
  local list = {}     -- { cand, opt, pinned }
  local top = nil
  local passthrough = false
  local last_opt = nil
  for cand in input:iter() do
    if passthrough then
      yield(cand)
    else
      if not run then
        local code = ctx.input:sub(cand._start + 1)
        local resolved = code:match("^[a-z']*")
        run = code:sub(#resolved + 1):match("^[2-9]+") or ""
        k = 0
        for _ in resolved:gmatch("[a-z]+") do k = k + 1 end
      end
      if run == "" then
        passthrough = true
        yield(cand)
      else
        local pinned = cand.quality >= PINNED_QUALITY
        local opt = option_of(cand, k, run)
        if opt then last_opt = opt else opt = last_opt end
        list[#list + 1] = { cand = cand, opt = opt, pinned = pinned }
        if not top and not pinned and option_of(cand, k, run) then
          top = opt
          if #top >= 2 then
            -- 第一个候选已经是多字母音节，不用调整
            for _, e in ipairs(list) do yield(e.cand) end
            list = {}
            passthrough = true
          end
        end
        if #list >= SCAN then break end
      end
    end
  end
  if passthrough and #list == 0 then return end
  -- 选出要优先的选项
  local want = nil
  for _, e in ipairs(list) do
    if not e.pinned and e.opt and #e.opt >= 2 then want = e.opt; break end
  end
  want = want or (run and first_letter[run:sub(1, 1)])
  local rest = {}
  local seen = {}
  for _, e in ipairs(list) do
    if e.pinned then yield(e.cand); seen[e.cand.text] = true end
  end
  local found = false
  for _, e in ipairs(list) do
    if not e.pinned and e.opt == want then found = true; break end
  end
  if not found and want and #want == 1 and list[1] then
    for _, c in ipairs(query_letter(env, ctx, list[1].cand._start, want)) do
      if not seen[c.text] then seen[c.text] = true; yield(c) end
    end
  end
  for _, e in ipairs(list) do
    if not e.pinned and not seen[e.cand.text] then
      if e.opt == want then yield(e.cand) else rest[#rest + 1] = e.cand end
    end
  end
  for _, c in ipairs(rest) do yield(c) end
  -- 超出扫描范围的候选照原样
  if #list >= SCAN then
    for cand in input:iter() do yield(cand) end
  end
end

return M
