const DB_NAME = 'encryption_chat_keys'
const DB_STORE = 'keys'
/** 旧版：全浏览器共用一个私钥 */
const LEGACY_PRIVATE_KEY_ID = 'my_private_key'
/**
 * 当前账号私钥必须使用此前缀。历史代码使用 pk_<userId>，易与「公钥 public key」混淆，
 * 且曾出现把公钥 CryptoKey 误写入 pk_* 的情况，导致解密永远失败。
 */
function secretKeyStorageId(userId: number) {
  return `sk_${userId}`
}

/** @deprecated 仅用于迁移与清理；新数据不得再写入 */
function legacyPublicKeyNamedSlot(userId: number) {
  return `pk_${userId}`
}

/** RSA-OAEP 私钥：放宽 hash 字段校验（IndexedDB 回读、部分浏览器下 algorithm.hash 表现不一致） */
function isStoredPrivateDecryptKey(key: CryptoKey): boolean {
  if (!key || key.type !== 'private') return false
  if (!key.usages.includes('decrypt')) return false
  const alg = key.algorithm as RsaHashedImportParams
  return alg?.name === 'RSA-OAEP'
}

/** 从 RSA 私钥导出与注册时一致的 SPKI Base64，用于与服务器 publicKey 比对 */
async function exportSpkiPublicBase64FromPrivate(privateKey: CryptoKey): Promise<string> {
  const jwk = (await window.crypto.subtle.exportKey('jwk', privateKey)) as JsonWebKey & {
    n?: string
    e?: string
  }
  if (!jwk.n || !jwk.e || jwk.kty !== 'RSA') {
    throw new Error('无法从私钥导出公钥')
  }
  const publicJwk: JsonWebKey = {
    kty: 'RSA',
    n: jwk.n,
    e: jwk.e,
    alg: jwk.alg,
    ext: true,
    key_ops: ['encrypt'],
  }
  const pub = await window.crypto.subtle.importKey(
    'jwk',
    publicJwk,
    { name: 'RSA-OAEP', hash: 'SHA-256' },
    false,
    ['encrypt'],
  )
  const spki = await window.crypto.subtle.exportKey('spki', pub)
  return btoa(String.fromCharCode(...new Uint8Array(spki)))
}

export interface CryptoLogEntry {
  step: number
  label: string
  value: string
  type: 'info' | 'key' | 'cipher' | 'plain'
}

export type CryptoLogger = (entry: CryptoLogEntry) => void

let _cryptoLogger: CryptoLogger | null = null

export function setCryptoLogger(logger: CryptoLogger | null) {
  _cryptoLogger = logger
}

function log(step: number, label: string, value: string, type: CryptoLogEntry['type'] = 'info') {
  if (_cryptoLogger) _cryptoLogger({ step, label, value, type })
}

async function openDB(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, 1)
    req.onupgradeneeded = () => req.result.createObjectStore(DB_STORE)
    req.onsuccess = () => resolve(req.result)
    req.onerror = () => reject(req.error)
  })
}

function idbGet(db: IDBDatabase, id: string): Promise<CryptoKey | null> {
  return new Promise((resolve, reject) => {
    const tx = db.transaction(DB_STORE, 'readonly')
    const req = tx.objectStore(DB_STORE).get(id)
    req.onsuccess = () => resolve((req.result as CryptoKey) || null)
    req.onerror = () => reject(req.error)
  })
}

function idbDelete(db: IDBDatabase, id: string): Promise<void> {
  return new Promise((resolve, reject) => {
    const tx = db.transaction(DB_STORE, 'readwrite')
    tx.objectStore(DB_STORE).delete(id)
    tx.oncomplete = () => resolve()
    tx.onerror = () => reject(tx.error)
  })
}

async function verifyPrivateMatchesServer(
  scoped: CryptoKey,
  serverPublicKeyBase64: string,
): Promise<boolean> {
  try {
    const derived = await exportSpkiPublicBase64FromPrivate(scoped)
    return derived.trim() === serverPublicKeyBase64.trim()
  } catch {
    return false
  }
}

export const cryptoService = {
  async generateKeyPair(): Promise<{ privateKey: CryptoKey; publicKey: string }> {
    const keyPair = await window.crypto.subtle.generateKey(
      { name: 'RSA-OAEP', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' },
      true,
      ['encrypt', 'decrypt'],
    )
    if (keyPair.privateKey.type !== 'private' || !keyPair.privateKey.usages.includes('decrypt')) {
      throw new Error('generateKeyPair: 浏览器返回的密钥不是 RSA-OAEP 私钥')
    }
    const exportedPublic = await window.crypto.subtle.exportKey('spki', keyPair.publicKey)
    const publicKeyBase64 = btoa(String.fromCharCode(...new Uint8Array(exportedPublic)))
    return { privateKey: keyPair.privateKey, publicKey: publicKeyBase64 }
  },

  async savePrivateKey(userId: number, privateKey: CryptoKey): Promise<void> {
    if (!isStoredPrivateDecryptKey(privateKey)) {
      throw new Error('savePrivateKey: 仅允许保存 RSA-OAEP 私钥（检测到公钥或用途不正确）')
    }
    const db = await openDB()
    return new Promise((resolve, reject) => {
      const tx = db.transaction(DB_STORE, 'readwrite')
      const store = tx.objectStore(DB_STORE)
      store.put(privateKey, secretKeyStorageId(userId))
      store.delete(legacyPublicKeyNamedSlot(userId))
      tx.oncomplete = () => resolve()
      tx.onerror = () => reject(tx.error)
    })
  },

  async deletePrivateKeyForUser(userId: number): Promise<void> {
    const db = await openDB()
    return new Promise((resolve, reject) => {
      const tx = db.transaction(DB_STORE, 'readwrite')
      const store = tx.objectStore(DB_STORE)
      store.delete(secretKeyStorageId(userId))
      store.delete(legacyPublicKeyNamedSlot(userId))
      tx.oncomplete = () => resolve()
      tx.onerror = () => reject(tx.error)
    })
  },

  /**
   * 读取当前账号私钥：优先 sk_<id>；否则从误用的 pk_<id> 迁移（仅当内存为私钥时）。
   * @param verifyAgainstServer 是否按服务器公钥强校验（仅初始化修复时开启）
   */
  async loadPrivateKey(
    userId: number,
    serverPublicKeyBase64?: string | null,
    verifyAgainstServer = true,
  ): Promise<CryptoKey | null> {
    const db = await openDB()
    const serverPk = serverPublicKeyBase64?.trim() || ''

    const finalizeScoped = async (scoped: CryptoKey, rowId: string): Promise<CryptoKey | null> => {
      if (!isStoredPrivateDecryptKey(scoped)) {
        await idbDelete(db, rowId)
        return null
      }
      if (verifyAgainstServer && serverPk) {
        const ok = await verifyPrivateMatchesServer(scoped, serverPk)
        if (!ok) {
          // 仅在初始化阶段按账号修复；运行期解密不应删除可用私钥
          return null
        }
      }
      return scoped
    }

    const sk = await idbGet(db, secretKeyStorageId(userId))
    if (sk) {
      const ok = await finalizeScoped(sk, secretKeyStorageId(userId))
      if (ok) {
        const legacyPk = await idbGet(db, legacyPublicKeyNamedSlot(userId))
        if (legacyPk && !isStoredPrivateDecryptKey(legacyPk)) {
          await idbDelete(db, legacyPublicKeyNamedSlot(userId))
        }
        return ok
      }
    }

    const mistakenPkRow = await idbGet(db, legacyPublicKeyNamedSlot(userId))
    if (mistakenPkRow) {
      if (!isStoredPrivateDecryptKey(mistakenPkRow)) {
        await idbDelete(db, legacyPublicKeyNamedSlot(userId))
      } else {
        const ok = await finalizeScoped(mistakenPkRow, legacyPublicKeyNamedSlot(userId))
        if (ok) {
          await this.savePrivateKey(userId, ok)
          return ok
        }
      }
    }

    const legacy = await idbGet(db, LEGACY_PRIVATE_KEY_ID)
    if (!legacy) return null

    if (!isStoredPrivateDecryptKey(legacy)) {
      await this.deleteLegacyPrivateKey()
      return null
    }

    // 如果不需要校验或没有服务器公钥，直接返回旧版私钥（允许解密历史消息）
    if (!verifyAgainstServer || !serverPk) {
      // 尝试迁移到新位置，但失败也不影响返回
      try {
        await this.savePrivateKey(userId, legacy)
        await this.deleteLegacyPrivateKey()
      } catch {}
      return legacy
    }
    
    // 需要校验时才检查是否匹配
    const match = await verifyPrivateMatchesServer(legacy, serverPk)
    if (!match) {
      // 不匹配时不删除，允许解密旧消息，但不迁移
      return legacy
    }
    await this.savePrivateKey(userId, legacy)
    await this.deleteLegacyPrivateKey()
    return legacy
  },

  async deleteLegacyPrivateKey(): Promise<void> {
    const db = await openDB()
    return new Promise((resolve, reject) => {
      const tx = db.transaction(DB_STORE, 'readwrite')
      tx.objectStore(DB_STORE).delete(LEGACY_PRIVATE_KEY_ID)
      tx.oncomplete = () => resolve()
      tx.onerror = () => reject(tx.error)
    })
  },

  async importPublicKey(publicKeyBase64: string): Promise<CryptoKey> {
    const binaryStr = atob(publicKeyBase64)
    const bytes = new Uint8Array(binaryStr.length)
    for (let i = 0; i < binaryStr.length; i++) bytes[i] = binaryStr.charCodeAt(i)
    return window.crypto.subtle.importKey(
      'spki',
      bytes.buffer,
      { name: 'RSA-OAEP', hash: 'SHA-256' },
      false,
      ['encrypt'],
    )
  },

  async encryptMessage(
    plaintext: string,
    receiverPublicKeyBase64: string,
    senderPublicKeyBase64: string,
  ): Promise<{ ciphertext: string; encryptedKeyForReceiver: string; encryptedKeyForSender: string }> {
    log(1, '原始明文', plaintext, 'plain')

    const aesKey = await window.crypto.subtle.generateKey(
      { name: 'AES-GCM', length: 256 },
      true,
      ['encrypt', 'decrypt'],
    )
    const rawAesKey = await window.crypto.subtle.exportKey('raw', aesKey)
    const aesKeyHex = Array.from(new Uint8Array(rawAesKey)).map((b) => b.toString(16).padStart(2, '0')).join('')
    log(2, '随机生成 AES-256 会话密钥', aesKeyHex.substring(0, 32) + '...', 'key')

    const iv = window.crypto.getRandomValues(new Uint8Array(12))
    const ivHex = Array.from(iv).map((b) => b.toString(16).padStart(2, '0')).join('')
    log(3, '随机生成 IV（初始化向量）', ivHex, 'key')

    const encoded = new TextEncoder().encode(plaintext)
    const encrypted = await window.crypto.subtle.encrypt({ name: 'AES-GCM', iv }, aesKey, encoded)

    const ivBase64 = btoa(String.fromCharCode(...iv))
    const cipherBase64 = btoa(String.fromCharCode(...new Uint8Array(encrypted)))
    const ciphertext = ivBase64 + ':' + cipherBase64
    log(4, 'AES-GCM 加密后密文（Base64）', cipherBase64.substring(0, 40) + '...', 'cipher')

    const receiverPubKey = await this.importPublicKey(receiverPublicKeyBase64)
    const encryptedForReceiver = await window.crypto.subtle.encrypt(
      { name: 'RSA-OAEP' },
      receiverPubKey,
      rawAesKey,
    )
    const encKeyForReceiverB64 = btoa(String.fromCharCode(...new Uint8Array(encryptedForReceiver)))
    log(5, 'RSA-OAEP 加密 AES 密钥（接收方公钥）', encKeyForReceiverB64.substring(0, 40) + '...', 'cipher')

    const senderPubKey = await this.importPublicKey(senderPublicKeyBase64)
    const encryptedForSender = await window.crypto.subtle.encrypt(
      { name: 'RSA-OAEP' },
      senderPubKey,
      rawAesKey,
    )
    const encKeyForSenderB64 = btoa(String.fromCharCode(...new Uint8Array(encryptedForSender)))
    log(6, 'RSA-OAEP 加密 AES 密钥（发送方公钥）', encKeyForSenderB64.substring(0, 40) + '...', 'cipher')
    log(7, '加密完成，密文已准备发送', `密文长度: ${ciphertext.length} 字符`, 'info')

    return {
      ciphertext,
      encryptedKeyForReceiver: encKeyForReceiverB64,
      encryptedKeyForSender: encKeyForSenderB64,
    }
  },

  async decryptMessage(
    ciphertext: string,
    encryptedAesKey: string,
    privateKey: CryptoKey,
    enableLog = false,
  ): Promise<string> {
    if (enableLog) log(1, '收到密文（Base64）', ciphertext.split(':')[1]?.substring(0, 40) + '...', 'cipher')
    if (enableLog) log(2, '收到加密的 AES 密钥（RSA-OAEP）', encryptedAesKey.substring(0, 40) + '...', 'cipher')

    if (privateKey.type !== 'private' || !privateKey.usages.includes('decrypt')) {
      throw new Error('解密需要 RSA 私钥（IndexedDB 中可能误存了公钥，请重新登录以修复）')
    }

    const encryptedKeyBytes = Uint8Array.from(atob(encryptedAesKey), (c) => c.charCodeAt(0))
    const rawAesKey = await window.crypto.subtle.decrypt(
      { name: 'RSA-OAEP' },
      privateKey,
      encryptedKeyBytes,
    )
    if (enableLog) {
      const aesKeyHex = Array.from(new Uint8Array(rawAesKey)).map((b) => b.toString(16).padStart(2, '0')).join('')
      log(3, '用私钥解密 AES 密钥成功', aesKeyHex.substring(0, 32) + '...', 'key')
    }

    const aesKey = await window.crypto.subtle.importKey(
      'raw',
      rawAesKey,
      { name: 'AES-GCM' },
      false,
      ['decrypt'],
    )

    const parts = ciphertext.split(':')
    const ivBase64 = parts[0] as string
    const cipherBase64 = parts[1] as string
    const iv = Uint8Array.from(atob(ivBase64), (c) => c.charCodeAt(0))
    const cipherBytes = Uint8Array.from(atob(cipherBase64), (c) => c.charCodeAt(0))
    if (enableLog) {
      const ivHex = Array.from(iv).map((b) => b.toString(16).padStart(2, '0')).join('')
      log(4, '提取 IV（初始化向量）', ivHex, 'key')
    }

    const decrypted = await window.crypto.subtle.decrypt({ name: 'AES-GCM', iv }, aesKey, cipherBytes)
    const plaintext = new TextDecoder().decode(decrypted)
    if (enableLog) log(5, 'AES-GCM 解密成功，还原明文', plaintext, 'plain')
    return plaintext
  },
}
