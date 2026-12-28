import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { parse } from 'yaml'
import { publicScenario, uniqueList } from '../src/api/catalog.ts'

export function readPublicScenarios(root: string) {
  if (!existsSync(root)) return []
  const files = readdirSync(root, { withFileTypes: true })
    .filter((item) => item.isDirectory())
    .map((item) => join(root, item.name, 'scenario.yml'))
    .filter((file) => existsSync(file))
    .sort()
  return uniqueList(
    files.map((file) => parse(readFileSync(file, 'utf8'))),
    publicScenario,
  )
}
