-- Eric输入法 v0.3：最近选过的候选排第一
--
-- Rime 自带的词频学习按累计次数排序：平时打「是」很多次，偶尔选三次「实」也超不过它。
-- 这个过滤器记下「编码 → 最近一次选的候选」，下次打同样的编码时把它放到第一位；
-- 之后选了别的（包括空格上屏第一个），记录就换成新的那个。
--
-- 用在雾凇全拼（rime_ice）和 9 键（t9）两个方案里，共用一份记录：
--   p<Tab>编码<Tab>文字[<Tab>拼音]   全拼的编码（字母，去掉分隔符）
--   t<Tab>编码<Tab>文字[<Tab>拼音]   9 键的编码（数字）；全拼里选的词也会换算成数字记一份，两种键盘互通
-- 拼音一列可选，音节之间用空格。记录文件是用户目录下的 eric_recent.txt，最多保留 MAX_ENTRIES 条。
--
-- 不会把普通候选挪到自定义词语 / 置顶 / 快捷短语（quality ≥ 50）前面；
-- 但同一档之间可以调整，例如 rq 出的几种日期格式，选过哪种下次就先出哪种。
--
-- v1.3 分词记忆：
--   - 记录里多存拼音（取自候选的拼音注释，如「qiu zhao」）
--   - 整段输入是分几次点选拼出来的（先选「秋」再选「招」），上屏时整段也记一条
--   - 下次同样的编码，候选里找不到记下的词时，直接补一个候选排第一，注释用记下的拼音，
--     9 键预编辑就按它显示成 qiu'zhao
--   - 9 键用户在拼音栏点过音节（输入串里带字母）时，记下的拼音要以这些字母开头才补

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
  return (code:lower():gsub("[%s']", ""))
end

-- 候选注释里的拼音（9 键是「qiu zhao」，全拼是「［qiu zhao］」）；不是拼音时返回 nil
local function pinyin_of(comment)
  if not comment or comment == "" then return nil end
  local body = comment:gsub("［", " "):gsub("］", " ")
  if body:find("[^a-z%s']") then return nil end
  local out = {}
  for p in body:gmatch("[a-z]+") do out[#out + 1] = p end
  if #out == 0 then return nil end
  return table.concat(out, " ")
end

local function path()
  local dir = rime_api and rime_api.get_user_data_dir and rime_api.get_user_data_dir() or "."
  return dir .. "/" .. FILE
end

-- 记录在同一个 Lua 环境里的所有方案实例之间共享
local store = nil   -- { p = {code = {text, t, py}}, t = {...} }
local tick = 0

local function load()
  if store then return store end
  store = { p = {}, t = {} }
  local f = io.open(path(), "r")
  if f then
    for line in f:lines() do
      local kind, code, rest = line:match("^([pt])\t([^\t]+)\t(.+)$")
      if kind then
        local text, py = rest:match("^([^\t]+)\t(.*)$")
        if not text then text = rest end
        tick = tick + 1
        store[kind][code] = { text = text, t = tick, py = (py and py ~= "") and py or nil }
      end
    end
    f:close()
  end
  return store
end

local function save()
  local all = {}
  for kind, map in pairs(store) do
    for code, e in pairs(map) do all[#all + 1] = { kind, code, e } end
  end
  table.sort(all, function(a, b) return a[3].t < b[3].t end)
  local from = math.max(1, #all - MAX_ENTRIES + 1)
  local f = io.open(path(), "w")
  if not f then return end
  for i = from, #all do
    local kind, code, e = all[i][1], all[i][2], all[i][3]
    if e.py then
      f:write(kind, "\t", code, "\t", e.text, "\t", e.py, "\n")
    else
      f:write(kind, "\t", code, "\t", e.text, "\n")
    end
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

-- 记一条：code 是去掉分隔符的原始输入（9 键可能夹着拼音栏点出来的字母）
local function put(env, code, text, py)
  if code == "" or text == "" or is_emoji(text) then return end
  local s = load()
  tick = tick + 1
  if env.t9 then
    s.t[to_digits(code)] = { text = text, t = tick, py = py }
  else
    s.p[code] = { text = text, t = tick, py = py }
    if code:match("^[a-z]+$") then
      tick = tick + 1
      s.t[to_digits(code)] = { text = text, t = tick, py = py }
    end
  end
end

local function record(env, cand, input)
  if not cand or cand.text == "" then return end
  if incognito() then return end
  local code = normalize(input:sub(cand._start + 1, cand._end))
  put(env, code, cand.text, pinyin_of(cand.comment))
  save()
end

-- 这次输入里点选过的各段（这版 librime-lua 没有 composition:toSegments，只能自己记）
local function add_pick(env, cand, input)
  local picks = env.picks
  -- 退回去重选：去掉起点不早于这次的
  while #picks > 0 and picks[#picks].s >= cand._start do picks[#picks] = nil end
  picks[#picks + 1] = {
    s = cand._start, e = cand._end, text = cand.text, py = pinyin_of(cand.comment),
    inp = input:sub(1, cand._end),   -- 上屏时核对，防止混进上一次没上屏就清掉的输入
  }
end

-- 上屏时：整段是分几次选出来的，就把整段也记一条（秋 + 招 → 秋招）
local function record_commit(env, ctx)
  local picks = env.picks
  env.picks = {}
  if incognito() then return end
  -- 最后一段可能没点选（空格上屏），把它也算上
  local seg = ctx.composition:back()
  local last = seg and seg:get_selected_candidate()
  if last and #picks > 0 and last._start == picks[#picks].e then
    picks[#picks + 1] = { s = last._start, e = last._end, text = last.text, py = pinyin_of(last.comment) }
  end
  if #picks < 2 or picks[1].s ~= 0 then return end
  local text, pys, all_py = "", {}, true
  for i, p in ipairs(picks) do
    if i > 1 and p.s ~= picks[i - 1].e then return end
    if p.inp and ctx.input:sub(1, p.e) ~= p.inp then return end
    text = text .. p.text
    if p.py then pys[#pys + 1] = p.py else all_py = false end
  end
  local code = normalize(ctx.input:sub(1, picks[#picks].e))
  put(env, code, text, all_py and table.concat(pys, " ") or nil)
  save()
end

local M = {}

function M.init(env)
  env.t9 = env.engine.schema.schema_id == "t9"
  env.picks = {}
  load()
  local ctx = env.engine.context
  local on_select = function(c)
    local ok, err = pcall(function()
      local seg = c.composition:back()
      local cand = seg and seg:get_selected_candidate()
      if cand then
        add_pick(env, cand, c.input)
        record(env, cand, c.input)
      end
    end)
    if not ok then log.warning("eric_recent: " .. tostring(err)) end
  end
  -- 分组 0：在引擎自己的处理（选完整段后直接上屏、清空输入）之前执行
  local ok, conn = pcall(function() return ctx.select_notifier:connect(on_select, 0) end)
  if not ok then conn = ctx.select_notifier:connect(on_select) end
  env.conn = conn
  local on_commit = function(c)
    local ok2, err = pcall(record_commit, env, c)
    if not ok2 then log.warning("eric_recent: " .. tostring(err)) end
  end
  env.conn2 = ctx.commit_notifier:connect(on_commit)
end

function M.fini(env)
  if env.conn then env.conn:disconnect() end
  if env.conn2 then env.conn2:disconnect() end
end

-- 候选里没找到记下的词时，能不能直接补一个
local function synth_ok(env, raw, e)
  if env.t9 then
    if not e.py then return false end
    local letters = raw:match("^[a-z]+")
    if letters and e.py:gsub(" ", ""):sub(1, #letters) ~= letters then return false end
    return true
  end
  return raw:match("^[a-z]+$") ~= nil
end

function M.func(input, env)
  local ctx = env.engine.context
  local s = load()
  local map = env.t9 and s.t or s.p
  local first = nil
  local want, entry, raw = nil, nil, nil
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
      raw = normalize(ctx.input:sub(cand._start + 1, cand._end))
      entry = map[env.t9 and to_digits(raw) or raw]
      want = entry and entry.text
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
      if #buf >= SCAN_LIMIT then break end
    end
  end
  if not done and first and want and synth_ok(env, raw, entry) then
    -- 没找到：补一个候选，放在置顶的后面
    local i = 1
    while buf[i] and buf[i].quality >= PINNED_QUALITY do
      yield(buf[i])
      i = i + 1
    end
    local c = Candidate("eric_recent", first._start, first._end, want, env.t9 and entry.py or "")
    c.quality = first.quality
    yield(c)
    seen[want] = true
    for j = i, #buf do
      if buf[j].text ~= want then yield(buf[j]) end
    end
  else
    for _, c in ipairs(buf) do yield(c) end
  end
  -- 超出扫描范围的候选照原样
  if not done and #buf >= SCAN_LIMIT then
    for cand in input:iter() do
      if not seen[cand.text] then seen[cand.text] = true; yield(cand) end
    end
  end
end

return M
