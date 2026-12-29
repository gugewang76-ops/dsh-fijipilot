// Stage the distributable files with fixed modes, independent of the build directory's umask.
import { checkRelease } from './release-match.mjs'
import { spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { chmodSync, copyFileSync, lstatSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../', import.meta.url))
const manifest = JSON.parse(readFileSync(join(root, 'package.json'), 'utf8'))
const npm = process.env.npm_execpath
if (!npm) throw new Error('Run npm run archive [-- <output directory>]')
const output = resolve(process.argv[2] || '.')
mkdirSync(output, { recursive: true })
const stage = mkdtempSync(join(tmpdir(), 'fijipilot-archive-'))

function copy(entry) {
  const parts = entry.split('/')
  let source = root
  for (const part of parts) {
    if (!/^[A-Za-z0-9_][A-Za-z0-9_.-]*$/.test(part)) throw new Error('Unexpected path: ' + entry)
    source = join(source, part)
    if (lstatSync(source).isSymbolicLink()) throw new Error('Unexpected link: ' + entry)
  }
  const st = lstatSync(source)
  if (st.isDirectory()) {
    const names = readdirSync(source)
    if (!names.length) throw new Error('Empty directory: ' + entry)
    for (const name of names.sort()) copy(entry + '/' + name)
  } else if (st.isFile()) {
    const destination = join(stage, ...parts)
    mkdirSync(dirname(destination), { recursive: true })
    copyFileSync(source, destination)
    chmodSync(destination, 0o644)
  } else throw new Error('Unexpected entry: ' + entry)
}

try {
  copy('package.json')
  for (const entry of manifest.files) {
    if (entry === 'src/*.js') {
      const files = readdirSync(join(root, 'src')).filter(file => file.endsWith('.js')).sort()
      if (!files.length) throw new Error('Missing client modules')
      for (const file of files) copy('src/' + file)
    } else copy(entry)
  }
  const jar = 'FijiPilot_Assistant.jar'
  const companion = join(stage, 'companion')
  const digest = createHash('sha256').update(readFileSync(join(companion, jar))).digest('hex')
  if (digest + '  ' + jar !== readFileSync(join(companion, 'SHA256SUMS'), 'utf8').trim()) {
    throw new Error('Fiji companion checksum mismatch')
  }
  checkRelease(stage, manifest.version)
  const result = spawnSync(process.execPath, [npm, 'pack', '--ignore-scripts', '--silent', '--pack-destination', output], {
    cwd: stage, stdio: 'inherit'
  })
  if (result.error) throw result.error
  if (result.status !== 0) throw new Error('npm pack failed')
} finally {
  rmSync(stage, { recursive: true, force: true })
}
