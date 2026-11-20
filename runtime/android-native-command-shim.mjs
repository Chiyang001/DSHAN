import { createRequire } from 'node:module'

// Keep upstream exports available to newer kernels while overriding Android file actions.
export * from './node_modules/@deepseek-ai/dsh-native-command/lib/index.js'

const bridge = createRequire(import.meta.url)('./android-native-command.cjs')

export const openNativePath = bridge.openNativePath
export const openNativeTextFile = bridge.openNativeTextFile
export const canOpenNativePath = bridge.canOpenNativePath
export const openNativeAssociatedPath = bridge.openNativeAssociatedPath
export const nativeFileApplications = bridge.nativeFileApplications
export const openNativeFileApplication = bridge.openNativeFileApplication
