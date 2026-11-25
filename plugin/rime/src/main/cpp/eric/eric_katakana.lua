-- Eric输入法：日语方案的平假名 / 片假名过滤器
-- katakana 开关关闭时：先给平假名，再给对应的片假名
-- katakana 开关打开时：先给片假名，再给平假名
-- 候选注释一律清空（Rime 给造句候选加的「☯」标记对假名输入没意义）

local function to_katakana(s)
  local out = {}
  for _, c in utf8.codes(s) do
    if c >= 0x3041 and c <= 0x3096 then
      c = c + 0x60
    elseif c == 0x309D or c == 0x309E then
      c = c + 0x60
    end
    out[#out + 1] = utf8.char(c)
  end
  return table.concat(out)
end

local function make(cand, text)
  return Candidate(cand.type, cand.start, cand._end, text, "")
end

local function filter(input, env)
  local kata = env.engine.context:get_option("katakana")
  for cand in input:iter() do
    local hira = cand.text
    local converted = to_katakana(hira)
    if converted == hira then
      yield(make(cand, hira))
    elseif kata then
      yield(make(cand, converted))
      yield(make(cand, hira))
    else
      yield(make(cand, hira))
      yield(make(cand, converted))
    end
  end
end

return filter
