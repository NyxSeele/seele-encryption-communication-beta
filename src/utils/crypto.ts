const DB_NAME = 'encryption_chat_keys'
const DB_STORE = 'keys'
const PRIVATE_KEY_ID = 'my_private_key'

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

export const cryptoService = {
  async generateKeyPair(): Promise<{ privateKey: CryptoKey; publicKey: string }> {
    const keyPair = await window.crypto.subtle.generateKey(
      { name: 'RSA-OAEP', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' },
      true,
      ['encrypt', 'decrypt'],
    )
    const exportedPublic = await window.crypto.subtle.exportKey('spki', keyPair.publicKey)
    const publicKeyBase64 = btoa(String.fromCharCode(...new Uint8Array(exportedPublic)))
    return { privateKey: keyPair.privateKey, publicKey: publicKeyBase64 }
  },

  async savePrivateKey(privateKey: CryptoKey): Promise<void> {
    const db = await openDB()
    return new Promise((resolve, reject) => {
      const tx = db.transaction(DB_STORE, 'readwrite')
      tx.objectStore(DB_STORE).put(privateKey, PRIVATE_KEY_ID)
      tx.oncomplete = () => resolve()
      tx.onerror = () => reject(tx.error)
    })
  },

  async loadPrivateKey(): Promise<CryptoKey | null> {
    const db = await openDB()
    return new Promise((resolve, reject) => {
      const tx = db.transaction(DB_STORE, 'readonly')
      const req = tx.objectStore(DB_STORE).get(PRIVATE_KEY_ID)
      req.onsuccess = () => resolve(req.result || null)
      req.onerror = () => reject(req.error)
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
    const aesKeyHex = Array.from(new Uint8Array(rawAesKey)).map(b => b.toString(16).padStart(2, '0')).join('')
    log(2, '随机生成 AES-256 会话密钥', aesKeyHex.substring(0, 32) + '...', 'key')

    const iv = window.crypto.getRandomValues(new Uint8Array(12))
    const ivHex = Array.from(iv).map(b => b.toString(16).padStart(2, '0')).join('')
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

    const encryptedKeyBytes = Uint8Array.from(atob(encryptedAesKey), (c) => c.charCodeAt(0))
    const rawAesKey = await window.crypto.subtle.decrypt(
      { name: 'RSA-OAEP' },
      privateKey,
      encryptedKeyBytes,
    )
    if (enableLog) {
      const aesKeyHex = Array.from(new Uint8Array(rawAesKey)).map(b => b.toString(16).padStart(2, '0')).join('')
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
      const ivHex = Array.from(iv).map(b => b.toString(16).padStart(2, '0')).join('')
      log(4, '提取 IV（初始化向量）', ivHex, 'key')
    }

    const decrypted = await window.crypto.subtle.decrypt({ name: 'AES-GCM', iv }, aesKey, cipherBytes)
    const plaintext = new TextDecoder().decode(decrypted)
    if (enableLog) log(5, 'AES-GCM 解密成功，还原明文', plaintext, 'plain')
    return plaintext
  },
}
