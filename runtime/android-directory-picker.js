import { fileURLToPath } from 'node:url'
import { createRequire } from 'node:module'
import { readFileSync, writeFileSync, renameSync } from 'node:fs'

/** Mount Android browse backend + standard browse UI surface. */
export const name = 'directory-picker-android'
export const inject = ['webServer', 'loader']

const SURFACE = '@deepseek-ai/dsh-client-ui-directory-picker-browse'
const backend = fileURLToPath(new URL('./android-directory-picker-backend.js', import.meta.url))
const require = createRequire(import.meta.url)

// The upstream browser assumes every listing is a real directory. Android's
// storage-location page is navigation only, so it must never become an Open
// or New folder target. Adapt the active kernel before its UI is registered.
export function patchBrowseClient(source) {
  if (source.includes('/* dshan-directory-target-v1 */')) return source
  // Recent kernels also ship this client with whitespace minified.
  const replacements = [
    [/const targetPath\s*=\s*selected\?\.path\s*\?\?\s*parent\?\.path\s*\?\?\s*null;/,
      '/* dshan-directory-target-v1 */\n' +
      '\t\t\tconst androidTargetPath = selected?.path ?? parent?.path ?? null;\n' +
      '\t\t\tconst targetPath = typeof androidTargetPath === "string" && androidTargetPath.startsWith("/") ? androidTargetPath : null;'],
    [/disabled:\s*parent\s*===\s*null\s*\|\|\s*loading\s*\|\|\s*parentInert\s*\|\|\s*draftPending,/,
      'disabled: targetPath === null || loading || parentInert || draftPending,'],
    [/const base\s*=\s*selected\?\.path\s*\?\?\s*parent\.path;/,
      'const base = targetPath ?? "/";'],
  ]
  for (const [before, after] of replacements) {
    if (!before.test(source)) throw new Error('当前内核的目录选择界面不兼容，请切回内置内核后重试')
    source = source.replace(before, after)
  }
  return source
}

export async function apply(ctx) {
  const client = require.resolve(`${SURFACE}/client`)
  const original = readFileSync(client, 'utf8')
  const updated = patchBrowseClient(original)
  if (updated !== original) {
    const temporary = `${client}.android.tmp`
    writeFileSync(temporary, updated)
    renameSync(temporary, client)
  }
  await ctx.effect(async () => {
    const ids = []
    const unmount = async () => {
      for (const id of [...ids].reverse()) {
        const entry = ctx.loader.store[id]
        if (entry === undefined) continue
        const disposal = entry.fiber?.dispose()
        ctx.loader.remove(id)
        await disposal
      }
    }
    try {
      // 0.3 ships the browse UI as a factory in the Web profile. The auto
      // plugin selects that factory and mounts the backend via the loader,
      // which redirects browse to our Android implementation.
      const entries = original.includes('directory.browser.web')
        ? ['@deepseek-ai/dsh-host-directory-picker-auto']
        : [backend, SURFACE]
      for (const name of entries) {
        const id = await ctx.loader.create({ name })
        ids.push(id)
        const entry = ctx.loader.resolve(id)
        if (entry.fiber === undefined) throw new Error(`directory-picker-android: failed to load ${name}`)
        await entry.fiber.await()
      }
    } catch (cause) {
      await unmount()
      throw cause
    }
    return unmount
  }, 'directory-picker-android: interaction entries')
}
