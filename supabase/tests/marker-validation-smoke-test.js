const expected = ["[[[MSL_P000001]]]", "[[[MSL_P000002]]]"];

function preservesParagraphMarkers(expected, translated) {
  const matches = [...translated.matchAll(/\[\[\[MSL_P\d{6}\]\]\]/g)];
  if (matches.length !== expected.length) return false;
  for (let i = 0; i < expected.length; i++) {
    if (matches[i][0] !== expected[i]) return false;
  }
  if (matches.length === 0) return false;
  if (translated.slice(0, matches[0].index).trim().length > 0) return false;
  for (let i = 0; i < matches.length; i++) {
    const start = matches[i].index + matches[i][0].length;
    const end = i + 1 < matches.length ? matches[i + 1].index : translated.length;
    if (!translated.slice(start, end).trim()) return false;
  }
  return true;
}

const cases = [
  ["valid", "[[[MSL_P000001]]]\nمرحبا\n[[[MSL_P000002]]]\nوداعا", true],
  ["missing", "[[[MSL_P000001]]]\nمرحبا", false],
  ["duplicate", "[[[MSL_P000001]]]\nمرحبا\n[[[MSL_P000001]]]\nتكرار", false],
  ["reordered", "[[[MSL_P000002]]]\nوداعا\n[[[MSL_P000001]]]\nمرحبا", false],
  ["empty-segment", "[[[MSL_P000001]]]\n\n[[[MSL_P000002]]]\nوداعا", false],
  ["leading-commentary", "هذه الترجمة:\n[[[MSL_P000001]]]\nمرحبا\n[[[MSL_P000002]]]\nوداعا", false],
];

for (const [name, input, expectedResult] of cases) {
  const actual = preservesParagraphMarkers(expected, input);
  if (actual !== expectedResult) throw new Error(`${name}: expected ${expectedResult}, got ${actual}`);
  console.log(`PASS ${name}`);
}
