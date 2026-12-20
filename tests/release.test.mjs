import { test } from 'node:test'
import assert from 'node:assert/strict'
import { checkRelease } from '../scripts/verify-apk.mjs'

const cert = 'a'.repeat(64)
const first = { id: 'music.luma', debug: false, version: '0.1.5', code: 8, cert }
const next = { ...first, version: '0.1.6', code: 9 }

test('first release anchors the signing chain, then requires the previous APK', () => {
  checkRelease(first, null, cert, 'v0.1.5')
  checkRelease(next, first, cert, 'v0.1.6')
  assert.throws(() => checkRelease(next, null, cert, 'v0.1.6'), /Previous/)
})
test('rejects mismatched, unconfigured and replaced certificates', () => {
  const other = 'b'.repeat(64)
  assert.throws(() => checkRelease(first, null, '', 'v0.1.5'), /invalid/)
  assert.throws(() => checkRelease(next, first, other, 'v0.1.6'), /certificate/)
  assert.throws(() => checkRelease({ ...next, cert: other }, first, other, 'v0.1.6'), /certificate/)
})
test('rejects wrong package, debug builds, tag mismatch, downgrade and replay', () => {
  for (const override of [{ id: 'music.luma.preview' }, { debug: true }, { code: 8 }, { code: 7 }, { version: '1.2.3' }]) {
    assert.throws(() => checkRelease({ ...next, ...override }, first, cert, 'v0.1.6'))
  }
})
