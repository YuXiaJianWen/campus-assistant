import { Capacitor, registerPlugin } from '@capacitor/core';

export interface HttpRequestOptions {
  method: string;
  url: string;
  headers?: Record<string, string>;
  body?: string;
  bodyBase64?: string;
  timeoutMs?: number;
  followRedirects?: boolean;
}

export interface HttpResponse {
  status: number;
  finalUrl: string;
  headers: Record<string, string>;
  setCookies: string[];
  bodyBase64: string;
  networkError?: string;
  timedOut?: boolean;
}

export interface QrLoginResult {
  code: string;
  authType: string;
  platform: string;
  schoolCode: string;
}

export interface BleDevice {
  id: string;
  name: string;
  rssi: number;
  manufacturerData?: string;
  serviceData?: string;
}

export interface QrLoginParams {
  authorizeUrl: string;
  token: string;
  port: number;
}

interface CampusNativePlugin {
  secureGet(options: { key: string }): Promise<{ value: string | null }>;
  secureSet(options: { key: string; value: string }): Promise<void>;
  secureDelete(options: { key: string }): Promise<void>;
  httpRequest(options: HttpRequestOptions): Promise<HttpResponse>;
  scanQr(): Promise<{ text: string | null }>;
  bleScan(options: { durationMs: number }): Promise<{ devices: BleDevice[]; error?: string | null }>;
  qrLogin(options: QrLoginParams): Promise<QrLoginResult & { message?: string }>;
  cancelQrLogin(): Promise<void>;
  openExternal(options: { url: string }): Promise<{ opened: boolean }>;
  appInfo(): Promise<{ version: string; build: string; platform: string }>;
  keepAwake(options: { enabled: boolean }): Promise<void>;
}

const plugin = registerPlugin<CampusNativePlugin>('CampusNative');

const isNative = (): boolean => Capacitor.isNativePlatform();

// ───────────────────────── 安全存储 ─────────────────────────

export async function secureGet(key: string): Promise<string | null> {
  if (isNative()) {
    const r = await plugin.secureGet({ key });
    return r.value ?? null;
  }
  return localStorage.getItem(`secure:${key}`);
}

export async function secureSet(key: string, value: string): Promise<void> {
  if (isNative()) {
    await plugin.secureSet({ key, value });
    return;
  }
  localStorage.setItem(`secure:${key}`, value);
}

export async function secureDelete(key: string): Promise<void> {
  if (isNative()) {
    await plugin.secureDelete({ key });
    return;
  }
  localStorage.removeItem(`secure:${key}`);
}

// ───────────────────────── HTTP ─────────────────────────

export async function nativeHttp(opts: HttpRequestOptions): Promise<HttpResponse> {
  if (isNative()) {
    return plugin.httpRequest(opts);
  }
  // 浏览器预览 / 单元测试环境的近似实现（不支持禁用重定向时的 Set-Cookie 读取）
  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), opts.timeoutMs ?? 15000);
    const res = await fetch(opts.url, {
      method: opts.method,
      headers: opts.headers,
      body: opts.bodyBase64 ? Uint8Array.from(atob(opts.bodyBase64), (c) => c.charCodeAt(0)) : opts.body,
      signal: controller.signal,
      redirect: opts.followRedirects === false ? 'manual' : 'follow',
    });
    clearTimeout(timer);
    const buf = new Uint8Array(await res.arrayBuffer());
    let bin = '';
    for (const b of buf) bin += String.fromCharCode(b);
    const headers: Record<string, string> = {};
    res.headers.forEach((v, k) => {
      headers[k.toLowerCase()] = v;
    });
    return {
      status: res.status,
      finalUrl: res.url,
      headers,
      setCookies: [],
      bodyBase64: btoa(bin),
    };
  } catch (e) {
    const msg = e instanceof Error ? e.message : String(e);
    return {
      status: 0,
      finalUrl: opts.url,
      headers: {},
      setCookies: [],
      bodyBase64: '',
      networkError: msg,
      timedOut: /abort|timeout/i.test(msg),
    };
  }
}

export function decodeBody(res: HttpResponse): string {
  if (!res.bodyBase64) return '';
  const bin = atob(res.bodyBase64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return new TextDecoder('utf-8').decode(bytes);
}

export function decodeBodyBytes(res: HttpResponse): Uint8Array {
  if (!res.bodyBase64) return new Uint8Array();
  const bin = atob(res.bodyBase64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return bytes;
}

// ───────────────────────── 其它原生能力 ─────────────────────────

export async function scanQr(): Promise<string | null> {
  if (!isNative()) throw new Error('扫码功能需要在 iOS 设备上使用');
  const r = await plugin.scanQr();
  return r.text ?? null;
}

export async function bleScan(durationMs = 8000): Promise<{ devices: BleDevice[]; error?: string | null }> {
  if (!isNative()) throw new Error('蓝牙搜索需要在 iOS 设备上使用');
  return plugin.bleScan({ durationMs });
}

export async function qrLogin(params: QrLoginParams): Promise<QrLoginResult & { message?: string }> {
  if (!isNative()) {
    throw new Error('易校园扫码授权需要在 iOS 设备上使用（需本机回调服务）');
  }
  return plugin.qrLogin(params);
}

export async function cancelQrLogin(): Promise<void> {
  if (isNative()) await plugin.cancelQrLogin();
}

export async function openExternal(url: string): Promise<boolean> {
  if (isNative()) {
    const r = await plugin.openExternal({ url });
    return !!r.opened;
  } else {
    const w = window.open(url, '_blank', 'noopener,noreferrer');
    return w != null;
  }
}

export async function appInfo(): Promise<{ version: string; build: string; platform: string }> {
  if (isNative()) return plugin.appInfo();
  return { version: 'dev', build: '0', platform: 'web' };
}

export async function keepAwake(enabled: boolean): Promise<void> {
  if (isNative()) await plugin.keepAwake({ enabled });
}

export { isNative };
