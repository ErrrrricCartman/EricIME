-- Eric输入法 v1.1：9 键左侧拼音栏的点选和撤销
--
-- 键盘左侧点选一个拼音时，要把当前段第一串数字的开头换成这个拼音（94826 点 zhuan → zhuan'），
-- 删除键要先撤销最后一次点选（zhuan'ni' → zhuan'64）。v1.0 是由键盘连发退格再重新输入编码，
-- 但前面已经选了部分候选（如「赚你」）时，Rime 的第一下退格会先撤销那次选择，编码就全乱了。
-- 现在改在 Rime 里直接改输入串：只动当前段，前面已选的部分（Segmentation::Reset 会保留）不受影响。
--
-- 键盘发命令的方式：F35 + 命令文字 + F35（F35 键盘上没有，不会和正常按键冲突）
--   p<拼音>  把当前段第一串数字的开头换成拼音
--   r<拼音>  先撤销最后一次点选，再换成这个拼音（全部点选完以后在左侧改选）
-- 删除键：光标在末尾、当前段有点选过的拼音时，撤销最后一个，不删按键。

local CMD_KEY = 0xffe0     -- XK_F35
local BACKSPACE = 0xff08
local kAccepted, kNoop = 1, 2
local MAX_CMD = 24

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

-- 当前段（还没选定的那一段）在输入串里的起点
local function active_start(ctx)
  local comp = ctx.composition
  if comp:empty() then return 0 end
  local seg = comp:back()
  if seg.status == "kSelected" or seg.status == "kConfirmed" then return seg._end end
  return seg._start
end

-- 输入串 = 前面已选的部分 + 当前段已点选的拼音（字母和分隔符）+ 其余（数字开头）
local function split(ctx)
  local input = ctx.input
  local start = active_start(ctx)
  local code = input:sub(start + 1)
  local resolved = code:match("^[a-z']*")
  return input:sub(1, start), resolved, code:sub(#resolved + 1)
end

local function undo_last(ctx)
  local head, resolved, rest = split(ctx)
  local before, last = resolved:match("^(.-)([a-z]+)'*$")
  if not last then return false end
  ctx.input = head .. before .. to_digits(last) .. rest
  return true
end

local function apply(ctx, py)
  if py == "" or py:find("[^a-z]") then return false end
  local head, resolved, rest = split(ctx)
  local run = rest:match("^[2-9]+")
  if not run or #py > #run or to_digits(py) ~= run:sub(1, #py) then return false end
  if resolved ~= "" and resolved:sub(-1) ~= "'" then resolved = resolved .. "'" end
  local after = rest:sub(#py + 1)
  -- 总是补分隔符：之后的数字算新的音节，不会和这个拼音连成一个（xi + 26 ≠ xian）
  local sep = after:sub(1, 1) == "'" and "" or "'"
  ctx.input = head .. resolved .. py .. sep .. after
  return true
end

local function run_cmd(ctx, cmd)
  local op, py = cmd:sub(1, 1), cmd:sub(2)
  if op == "p" then
    apply(ctx, py)
  elseif op == "r" then
    if undo_last(ctx) then apply(ctx, py) end
  end
end

local M = {}

function M.init(env)
  env.cmd = nil
end

function M.func(key, env)
  local ctx = env.engine.context
  local code = key.keycode
  if env.cmd then
    if key:release() then return kAccepted end
    if code == CMD_KEY then
      local cmd = env.cmd
      env.cmd = nil
      local ok, err = pcall(run_cmd, ctx, cmd)
      if not ok then log.warning("eric_t9edit: " .. tostring(err)) end
      return kAccepted
    end
    if code >= 0x20 and code < 0x7f and #env.cmd < MAX_CMD then
      env.cmd = env.cmd .. string.char(code)
      return kAccepted
    end
    -- 命令没收完就来了别的键：放弃命令，按正常按键处理
    env.cmd = nil
  end
  if code == CMD_KEY then
    if not key:release() then env.cmd = "" end
    return kAccepted
  end
  if code == BACKSPACE and not key:release() and not key:ctrl() and not key:alt() and not key:shift()
      and ctx:is_composing() and ctx.caret_pos == #ctx.input then
    local ok, done = pcall(undo_last, ctx)
    if ok and done then return kAccepted end
  end
  return kNoop
end

return M
