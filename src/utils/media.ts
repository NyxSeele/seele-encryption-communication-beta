/** 后端静态资源（头像、上传文件）；开发时由 Vite 代理到8080 */
const BACKEND_ORIGIN =
  typeof import.meta !== 'undefined' && import.meta.env?.DEV
    ? `${typeof location !== 'undefined' ? location.origin : 'http://localhost:5173'}`
    : typeof location !== 'undefined'
      ? location.origin
      : ''

/**
 * 将接口返回的 avatarUrl / fileUrl 转为可直接给 <img>/<el-avatar> 使用的地址。
 * 已是绝对地址则原样返回；相对路径用当前站点 origin（开发环境下走 Vite 代理）。
 */
export function resolveMediaUrl(url: string | undefined | null): string | undefined {
  if (url == null || !String(url).trim()) return undefined
  const u = String(url).trim()
  if (u.startsWith('http://') || u.startsWith('https://') || u.startsWith('data:') || u.startsWith('blob:'))
    return u
  if (u.startsWith('/')) return `${BACKEND_ORIGIN}${u}`
  return `${BACKEND_ORIGIN}/${u}`
}
