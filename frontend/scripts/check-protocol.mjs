// 对应功能：EXT-01 问卷协议、SCL-01 量表格式、SCL-02 量表校验
// 用 JSON Schema 校验 protocol/samples、data/scales/public 和本机的 data/scales/restricted（不进仓库，有就查）里的数据。
import { readdirSync, readFileSync, existsSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import Ajv2020 from 'ajv/dist/2020.js'
import addFormats from 'ajv-formats'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..')
const readJson = (path) => JSON.parse(readFileSync(path, 'utf8'))

const ajv = new Ajv2020({ allErrors: true, strict: true, strictRequired: false, allowUnionTypes: true })
addFormats(ajv)
const validators = {
  survey: ajv.compile(readJson(join(root, 'protocol', 'survey.schema.json'))),
  scale: ajv.compile(readJson(join(root, 'protocol', 'scale.schema.json'))),
}

const listJson = (folder) =>
  existsSync(folder)
    ? readdirSync(folder)
        .filter((name) => name.endsWith('.json'))
        .map((name) => join(folder, name))
    : []

const targets = [
  ...listJson(join(root, 'protocol', 'samples')).map((path) => ({ path, kind: path.includes('scale-') ? 'scale' : 'survey' })),
  ...listJson(join(root, 'data', 'scales', 'public')).map((path) => ({ path, kind: 'scale' })),
  ...listJson(join(root, 'data', 'scales', 'restricted')).map((path) => ({ path, kind: 'scale' })),
  ...listJson(join(root, 'backend', 'src', 'test', 'resources', 'scales')).map((path) => ({ path, kind: 'scale' })),
]

let failed = 0
for (const { path, kind } of targets) {
  const validate = validators[kind]
  const name = path.slice(root.length + 1)
  if (validate(readJson(path))) {
    console.log(`通过  ${name}`)
  } else {
    failed += 1
    console.error(`失败  ${name}`)
    console.error(validate.errors.slice(0, 8))
  }
}

console.log(`共 ${targets.length} 个文件，失败 ${failed} 个`)
process.exit(failed === 0 ? 0 : 1)
