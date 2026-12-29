import { secureDelete, secureGet, secureSet } from '../native';

/** 敏感凭据（密码、会话）只写入 iOS Keychain。 */
export class KeychainStore {
  async get(key: string): Promise<string | null> {
    return secureGet(key);
  }
  async set(key: string, value: string): Promise<void> {
    await secureSet(key, value);
  }
  async remove(key: string): Promise<void> {
    await secureDelete(key);
  }

  async getJson<T>(key: string): Promise<T | null> {
    const raw = await this.get(key);
    if (!raw) return null;
    try {
      return JSON.parse(raw) as T;
    } catch {
      return null;
    }
  }

  async setJson(key: string, value: unknown): Promise<void> {
    await this.set(key, JSON.stringify(value));
  }
}

const PREFIX = 'campus:user:';

/**
 * 普通业务数据（课表缓存、常用设备、订单、电费历史等）按用户隔离保存在本机。
 * 目录名使用 userKey（哈希），不落盘明文账号。
 */
export class UserStore {
  private fileKey(userKey: string, name: string): string {
    return `${PREFIX}${userKey}:${name}`;
  }

  loadJson<T>(userKey: string, name: string, fallback: T): T {
    const raw = localStorage.getItem(this.fileKey(userKey, name));
    if (!raw) return fallback;
    try {
      const parsed = JSON.parse(raw) as T;
      return parsed ?? fallback;
    } catch {
      return fallback;
    }
  }

  saveJson(userKey: string, name: string, value: unknown): void {
    try {
      localStorage.setItem(this.fileKey(userKey, name), JSON.stringify(value));
    } catch {
      // 存储空间不足时静默失败，不阻塞主流程
    }
  }

  clearUser(userKey: string): void {
    const toRemove: string[] = [];
    const p = `${PREFIX}${userKey}:`;
    for (let i = 0; i < localStorage.length; i++) {
      const k = localStorage.key(i);
      if (k && k.startsWith(p)) toRemove.push(k);
    }
    for (const k of toRemove) localStorage.removeItem(k);
  }
}
