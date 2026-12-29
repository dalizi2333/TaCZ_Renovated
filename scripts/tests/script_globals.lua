-- Run inside the actual secureStandardGlobals factory, not JsePlatform defaults.
-- Start with a real string.* call so the unfixed factory reproduces the nil-index error.
assert(string.format("%s %.1f %02d", "heat", 12.5, 3) == "heat 12.5 03")
assert(type(string) == "table")

-- Both global functions and the shared string metatable must work.
assert(string.sub("tacz", 2, -2) == "ac")
assert(string.sub("tacz", 8) == "")
assert(("MAG %02d"):format(7) == "MAG 07")
assert(("tacz"):sub(2, 3) == "ac")
assert(string.lower("TaCZ") == "tacz")
assert(string.upper("TaCZ") == "TACZ")
assert(string.len("tacz") == 4)
assert(string.rep("ab", 3) == "ababab")
assert(string.reverse("tacz") == "zcat")
local first, last = string.find("gun:ak47", "ak%d+")
assert(first == 5 and last == 8)
assert(string.match("gun:ak47", "gun:(%w+)") == "ak47")
local replaced, count = string.gsub("ak47-ak74", "ak", "AK")
assert(replaced == "AK47-AK74" and count == 2)
local words = {}
for word in string.gmatch("one two", "%w+") do
    table.insert(words, word)
end
assert(table.concat(words, ":") == "one:two")
local a, b = string.byte("ab", 1, 2)
assert(a == 97 and b == 98)
assert(string.char(a, b) == "ab")
assert(type(string.dump(function() return 42 end)) == "string")

-- Existing curated libraries remain usable.
assert(math.floor(3.75) == 3)
assert(bit32.band(7, 3) == 3)
assert(type(pcall) == "function" and type(assert) == "function")

-- TACZ 1.2.0-hotfix2 sandbox: the factory removes dynamic loaders and package.
-- ScriptManager#createGlobals installs its own restricted require() afterwards; the
-- factory itself must not expose PackageLib or require().
-- Absence of these libraries is NOT a claim of a complete security sandbox.
for _, name in ipairs({"load", "loadfile", "dofile", "package", "require", "coroutine", "io", "os", "luajava", "debug"}) do
    assert(_G[name] == nil, "Unexpected global library: " .. name)
end

-- Recreating Globals must not reuse a previous manager's globals tables.
assert(_G.regression_marker == nil)
_G.regression_marker = true
