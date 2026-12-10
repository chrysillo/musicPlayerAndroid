const test = require('node:test');
const assert = require('node:assert');
const { format } = require('../../main/assets/js/format.js');

test('time', () => {
  assert.strictEqual(format.time(0), '0:00');
  assert.strictEqual(format.time(75000), '1:15');
  assert.strictEqual(format.time(599999), '9:59');
  assert.strictEqual(format.time(3723000), '1:02:03');
  assert.strictEqual(format.time(-5), '0:00');
  assert.strictEqual(format.time(NaN), '0:00');
  assert.strictEqual(format.time(undefined), '0:00');
});
