-- Eric输入法 v0.3：最近选过的候选排第一
--
-- Rime 自带的词频学习按累计次数排序：平时打「是」很多次，偶尔选三次「实」也超不过它。
-- 这个过滤器记下「编码 → 最近一次选的候选」，下次打同样的编码时把它放到第一位；
-- 之后选了别的（包括空格上屏第一个），记录就换成新的那个。
--
-- 用在雾凇全拼（rime_ice）和 9 键（t9）两个方案里，共用一份记录：
--   p<Tab>编码<Tab>文字   全拼的编码（字母，去掉分隔符）
--   t<Tab>编码<Tab>文字   9 键的编码（数字）；全拼里选的词也会换算成数字记一份，两种键盘互通
-- 记录文件是用户目录下的 eric_recent.txt，最多保留 MAX_ENTRIES 条。
--
-- 不会把普通候选挪到自定义词语 / 置顶 / 快捷短语（quality ≥ 50）前面；
-- 但同一档之间可以调整，例如 rq 出的几种日期格式，选过哪种下次就先出哪种。

local MAX_ENTRIES = 3000
local SCAN_LIMIT = 80        -- 最多往后找这么多个候选
local PINNED_QUALITY = 50    -- 高于这个的候选是自定义短语（置顶），不压它

local FILE = "eric_recent.txt"

local digit_of = {}
do
  local groups = { "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz" }
  for i, g in ipairs(groups) do
    for c in g:gmatch(".") do digit_of[c] = tostring(i + 1) end
  end
end

local function to_digits(code)
  return (code:gsub("[a-z]", function(c) return digit_of[c] or c end))
end

local function normalize(code)
  return code:lower():gsub("[%s']", "")
end

local function path()
  local dir = rime_api and rime_api.get_user_data_dir and rime_api.get_user_data_dir() or "."
  return dir .. "/" .. FILE
end

-- 记录在同一个 Lua 环境里的所有方案实例之间共享
local store = nil   -- { p = {code = {text, t}}, t = {...} }
local tick = 0

local function load()
  if store then return store end
  store = { p = {}, t = {} }
  local f = io.open(path(), "r")
  if f then
    for line in f:lines() do
      local kind, code, text = line:match("^([pt])\t([^\t]+)\t(.+)$")
      if kind then
        tick = tick + 1
        store[kind][code] = { text = text, t = tick }
      end
    end
    f:close()
  end
  return store
end

local function save()
  local all = {}
  for kind, map in pairs(store) do
    for code, e in pairs(map) do all[#all + 1] = { kind, code, e.text, e.t } end
  end
  table.sort(all, function(a, b) return a[4] < b[4] end)
  local from = math.max(1, #all - MAX_ENTRIES + 1)
  local f = io.open(path(), "w")
  if not f then return end
  for i = from, #all do
    local e = all[i]
    f:write(e[1], "\t", e[2], "\t", e[3], "\n")
  end
  f:close()
  if from > 1 then
    -- 超出上限时，内存里也把旧的去掉
    for i = 1, from - 1 do store[all[i][1]][all[i][2]] = nil end
  end
end

local function is_emoji(text)
  for _, c in utf8.codes(text) do
    if c >= 0x1F000 or (c >= 0x2600 and c <= 0x27BF) then return true end
  end
  return false
end

-- 无痕模式：Eric输入法在用户目录放一个 eric_incognito 文件
local function incognito()
  local dir = rime_api and rime_api.get_user_data_dir and rime_api.get_user_data_dir() or "."
  local f = io.open(dir .. "/eric_incognito", "r")
  if f then f:close(); return true end
  return false
end

local function record(env, cand, input)
  if not cand or cand.text == "" or is_emoji(cand.text) then return end
  if incognito() then return end
  local code = normalize(input:sub(cand._start + 1, cand._end))
  if code == "" then return end
  local s = load()
  tick = tick + 1
  if env.t9 then
    s.t[to_digits(code)] = { text = cand.text, t = tick }
  else
    s.p[code] = { text = cand.text, t = tick }
    if code:match("^[a-z]+$") then
      tick = tick + 1
      s.t[to_digits(code)] = { text = cand.text, t = tick }
    end
  end
  save()
end

local M = {}

function M.init(env)
  env.t9 = env.engine.schema.schema_id == "t9"
  load()
  local ctx = env.engine.context
  local on_select = function(c)
    local ok, err = pcall(function()
      local seg = c.composition:back()
      if seg then record(env, seg:get_selected_candidate(), c.input) end
    end)
    if not ok then log.warning("eric_recent: " .. tostring(err)) end
  end
  -- 分组 0：在引擎自己的处理（选完整段后直接上屏、清空输入）之前执行
  local ok, conn = pcall(function() return ctx.select_notifier:connect(on_select, 0) end)
  if not ok then conn = ctx.select_notifier:connect(on_select) end
  env.conn = conn
end

function M.fini(env)
  if env.conn then env.conn:disconnect() end
end

function M.func(input, env)
  local ctx = env.engine.context
  local s = load()
  local map = env.t9 and s.t or s.p
  local first = nil
  local want = nil
  local buf = {}
  local done = false
  -- 去重：Rime 的 uniquifier 只和「已经交给菜单的候选」比。Lua 过滤器取下一个候选时，
  -- 上一个还没进菜单，所以相邻的重复（置顶的「是」和普通的「是」、9 键简拼辅助翻译器出的同一个词）
  -- uniquifier 看不到，这里整段自己去重。
  local seen = {}
  for cand in input:iter() do
    if seen[cand.text] then
      -- 跳过重复
    elseif done then
      seen[cand.text] = true
      yield(cand)
    elseif not first then
      seen[cand.text] = true
      first = cand
      local code = normalize(ctx.input:sub(cand._start + 1, cand._end))
      if env.t9 then code = to_digits(code) end
      local e = map[code]
      want = e and e.text
      if not want or want == cand.text then
        yield(cand)
        done = true
      else
        buf[1] = cand
      end
    elseif cand.text == want and cand._start == first._start and cand._end == first._end
        and not (first.quality >= PINNED_QUALITY and cand.quality < PINNED_QUALITY) then
      seen[cand.text] = true
      yield(cand)
      for _, c in ipairs(buf) do yield(c) end
      buf = {}
      done = true
    else
      seen[cand.text] = true
      buf[#buf + 1] = cand
      if #buf >= SCAN_LIMIT then
        for _, c in ipairs(buf) do yield(c) end
        buf = {}
        done = true
      end
    end
  end
  for _, c in ipairs(buf) do yield(c) end
end

return M
