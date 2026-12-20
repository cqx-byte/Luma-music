import { execFileSync } from 'node:child_process'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

const firstCode = 8
const appId = 'music.luma'

export function inspectApk(file) {
  const build = join(process.env.ANDROID_HOME, 'build-tools', '37.0.0')
  const run = (exe, args) => execFileSync(exe, args, { encoding: 'utf8', maxBuffer: 8 * 1024 * 1024 })
  const manifest = run(join(build, 'aapt'), ['dump', 'badging', file])
  const signature = run('java', ['-jar', join(build, 'lib', 'apksigner.jar'), 'verify', '--print-certs', file])
  // Build Tools 37 prefixes the certificate with e.g. "V2 Signer:".
  const lines = signature.matchAll(/^(?:V[\d.]+ Signer:|Signer #\d+) certificate SHA-256 digest: ([a-f0-9]{64})/gmi)
  const certs = [...new Set(Array.from(lines, match => match[1].toLowerCase()))]
  if (certs.length !== 1) throw Error('Expected one verified APK signer')
  const pkg = manifest.match(/^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'/m)
  if (!pkg) throw Error('APK package metadata missing')
  return { id: pkg[1], code: Number(pkg[2]), version: pkg[3], cert: certs[0],
    debug: /^application-debuggable/m.test(manifest) }
}

export function checkRelease(current, previous, fingerprint, tag) {
  if (!/^[a-f0-9]{64}$/i.test(fingerprint)) throw Error('Missing or invalid LUMA_CERT_SHA256')
  for (const apk of [current, previous].filter(Boolean)) {
    if (apk.id !== appId || apk.debug) throw Error('Unexpected package or debuggable build')
    if (apk.cert !== fingerprint.toLowerCase()) throw Error('Signing certificate mismatch')
  }
  if (!/^v\d+\.\d+\.\d+$/.test(tag) || tag !== 'v' + current.version) throw Error('Tag and versionName must match')
  if (!previous && current.code !== firstCode) throw Error('Previous signed APK is required')
  if (previous && (previous.code < firstCode || current.code <= previous.code)) throw Error('versionCode must increase')
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  const [file, tag, prior] = process.argv.slice(2)
  const current = inspectApk(file)
  const previous = prior ? inspectApk(prior) : undefined
  checkRelease(current, previous, process.env.LUMA_CERT_SHA256, tag)
  console.log(JSON.stringify({ current, previous }, null, 2))
}
