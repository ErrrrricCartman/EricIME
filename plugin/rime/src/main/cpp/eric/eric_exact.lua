-- Eric输入法 v1.3：完全匹配的候选排在模糊音、纠错、补全出来的候选前面
--
-- 例：9 键打 58948（lu zhu），以前第一个是「据系统」（ju xi t，最后一个音节只按了声母，
-- 由 eric_t9tail 补出来），「露珠」反而排在后面。
--
-- 用候选的拼音注释（spelling_hints，写的是词库里的真实拼音）和输入码比较，分三类：
--   exact  拼音逐字对上输入（9 键比数字，26 键比字母）
--   abbr   每个音节只取了开头一部分（简拼、最后一个音节只打声母）
--   fuzzy  其它：模糊音、纠错、补全出多余音节
-- 只在「覆盖整段输入」的候选之间调整，稳定排序：
--   置顶 / 自定义短语（quality ≥ 50）始终最前
--   fuzzy 一律排到 exact 后面
--   abbr 只在有「两个音节以上、完全匹配的词」时才往后排。只按 94 想出「中国」时，
--     完全匹配的只有单字（一、西），这时不动，免得简拼的词被几十个单字压下去
--   没有拼音注释的候选（Emoji、繁体等）跟着前一个走
--
-- 26 键的雾凇方案里 corrector 会把拼音注释清掉，所以分两步挂：
--   lua_filter@*eric_exact@mark  放在最前面，只记下每个候选的类型
--   lua_filter@*eric_exact       放在后面真正排序，注释没了就查 mark 记下的
-- 9 键方案不清注释，只挂后一个。

local SCAN = 120
local PINNED_QUALITY = 50

local digit_of = {}
do
  local groups = { "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz" }
  for i, g in ipairs(groups) do
    for c in g:gmatch(".") do digit_of[c] = tostring(i + 1) end
  end
end

local function to_digits(s)
  return (s:gsub("[a-z]", function(c) return digit_of[c] or c end))
end

-- 26 键：ü 的几种写法统一（lue / lve、ju / jv）
local function norm_letters(s)
  s = s:gsub("([nl])ue", "%1ve")
  s = s:gsub("([jqxy])v", "%1u")
  return s
end

local function syllables(comment)
  if not comment or comment == "" then return nil end
  local body = comment:gsub("［", " "):gsub("］", " ")
  if body:find("[^a-z%s']") then return nil end
  local out = {}
  for p in body:gmatch("[a-z]+") do out[#out + 1] = p end
  if #out == 0 then return nil end
  return out
end

local function classify(syl, code, t9)
  local parts = {}
  for i, s in ipairs(syl) do parts[i] = t9 and to_digits(s) or norm_letters(s) end
  if table.concat(parts) == code then return "exact" end
  -- 每个音节取一个非空前缀，能不能正好拼出输入码
  local cur = { [0] = true }
  for i = 1, #parts do
    local nxt, any = {}, false
    local p = parts[i]
    for pos in pairs(cur) do
      for l = 1, #p do
        if code:sub(pos + l, pos + l) ~= p:sub(l, l) then break end
        nxt[pos + l] = true
        any = true
      end
    end
    if not any then return "fuzzy" end
    cur = nxt
  end
  if cur[#code] then return "abbr" end
  return "fuzzy"
end

local function code_of(ctx, cand, t9)
  local code = ctx.input:sub(cand._start + 1, cand._end):lower():gsub("[%s']", "")
  if t9 then return to_digits(code) end
  return norm_letters(code)
end

-- mark 记下的类型，在同一个 Lua 环境里共享；输入变了就清空
local marks = { input = nil, map = {} }

local function key_of(cand)
  return cand._start .. ":" .. cand._end .. ":" .. cand.text
end

local function info_of(ctx, cand, t9)
  local syl = syllables(cand.comment)
  if syl then
    return { cls = classify(syl, code_of(ctx, cand, t9), t9), n = #syl }
  end
  if marks.input == ctx.input then return marks.map[key_of(cand)] end
  return nil
end

local M = {}

function M.init(env)
  env.t9 = env.engine.schema.schema_id == "t9"
  env.mark = env.name_space:gsub("^%*", ""):match("mark$") ~= nil
end

local function mark(input, env)
  local ctx = env.engine.context
  if marks.input ~= ctx.input then
    marks.input = ctx.input
    marks.map = {}
  end
  for cand in input:iter() do
    local k = key_of(cand)
    if marks.map[k] == nil then
      local syl = syllables(cand.comment)
      if syl then
        marks.map[k] = { cls = classify(syl, code_of(ctx, cand, env.t9), env.t9), n = #syl }
      else
        marks.map[k] = false
      end
    end
    yield(cand)
  end
end

function M.func(input, env)
  if env.mark then return mark(input, env) end
  local ctx = env.engine.context
  local list = {}
  local first, overflow = nil, nil
  for cand in input:iter() do
    if not first then first = cand end
    if cand._start ~= first._start or cand._end ~= first._end or #list >= SCAN then
      overflow = cand
      break
    end
    local info = info_of(ctx, cand, env.t9) or nil
    list[#list + 1] = {
      cand = cand,
      pinned = cand.quality >= PINNED_QUALITY,
      cls = info and info.cls or nil,
      n = info and info.n or 0,
      sentence = cand.type == "sentence",
    }
  end
  -- 有没有两个音节以上、完全匹配的词（造句不算）
  local strict = false
  for _, e in ipairs(list) do
    if not e.pinned and e.cls == "exact" and e.n >= 2 and not e.sentence then
      strict = true
      break
    end
  end
  local front, back = {}, {}
  local prev_late = false
  for _, e in ipairs(list) do
    if e.pinned then
      yield(e.cand)
    else
      local late
      if e.cls == nil then
        late = prev_late
      else
        late = e.cls == "fuzzy" or (e.cls == "abbr" and strict)
      end
      prev_late = late
      if late then back[#back + 1] = e.cand else front[#front + 1] = e.cand end
    end
  end
  for _, c in ipairs(front) do yield(c) end
  for _, c in ipairs(back) do yield(c) end
  if overflow then
    yield(overflow)
    for cand in input:iter() do yield(cand) end
  end
end

return M
