// Same rules as PasswordGenerator.java: at least one of each character type, 20 characters long.
function generatePassword(length = 20) {
  const groups = ["ABCDEFGHIJKLMNOPQRSTUVWXYZ", "abcdefghijklmnopqrstuvwxyz", "0123456789", "!@#$()"];
  const all = groups.join("");

  // Plain "value % max" would pick some characters slightly more often, so uneven leftovers are redrawn.
  function randomBelow(max) {
    const limit = Math.floor(0x100000000 / max) * max;
    const box = new Uint32Array(1);
    do crypto.getRandomValues(box); while (box[0] >= limit);
    return box[0] % max;
  }

  const chars = groups.map(group => group[randomBelow(group.length)]);
  while (chars.length < length) chars.push(all[randomBelow(all.length)]);
  for (let i = chars.length - 1; i > 0; i--) {
    const j = randomBelow(i + 1);
    [chars[i], chars[j]] = [chars[j], chars[i]];
  }
  return chars.join("");
}

if (typeof module !== "undefined") module.exports = { generatePassword };
