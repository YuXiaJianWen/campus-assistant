import { decodeBody, decodeBodyBytes, HttpRequestOptions, HttpResponse, nativeHttp } from '../native';

export interface HttpResult {
  status: number;
  finalUrl: string;
  headers: Record<string, string>;
  setCookies: string[];
  text: string;
  bytes: Uint8Array;
  networkError?: string;
  timedOut?: boolean;
}

/** 手工 Cookie 罐：按域名保存，避免依赖系统共享 Cookie（不同账号互不串）。 */
export class CookieJar {
  private jar = new Map<string, Map<string, string>>();

  save(url: string, setCookies: string[]): void {
    let host: string;
    try {
      host = new URL(url).hostname.toLowerCase();
    } catch {
      return;
    }
    for (const raw of setCookies) {
      const parts = raw.split(';');
      const pair = parts[0] ?? '';
      const eq = pair.indexOf('=');
      if (eq <= 0) continue;
      const name = pair.slice(0, eq).trim();
      const value = pair.slice(eq + 1).trim();
      const lower = raw.toLowerCase();
      const expired = /max-age\s*=\s*0\b/.test(lower);
      let m = this.jar.get(host);
      if (expired) {
        m?.delete(name);
        continue;
      }
      if (!m) {
        m = new Map();
        this.jar.set(host, m);
      }
      m.set(name, value);
    }
  }

  header(url: string): string | null {
    let host: string;
    try {
      host = new URL(url).hostname.toLowerCase();
    } catch {
      return null;
    }
    const m = this.jar.get(host);
    if (!m || m.size === 0) return null;
    return Array.from(m.entries())
      .map(([k, v]) => `${k}=${v}`)
      .join('; ');
  }

  get(url: string, name: string): string | null {
    try {
      return this.jar.get(new URL(url).hostname.toLowerCase())?.get(name) ?? null;
    } catch {
      return null;
    }
  }

  clear(): void {
    this.jar.clear();
  }
}

export interface RequestInitLite {
  method: string;
  url: string;
  headers?: Record<string, string>;
  body?: string;
  form?: Record<string, string>;
  timeoutMs?: number;
  followRedirects?: boolean;
  jar?: CookieJar;
}

const DEFAULT_TIMEOUT = 15000;

/** 统一走原生 URLSession（WKWebView 内直接 fetch 会受 CORS 限制）。 */
export async function httpRequest(init: RequestInitLite): Promise<HttpResult> {
  const headers: Record<string, string> = { ...(init.headers ?? {}) };
  let body = init.body;
  if (init.form) {
    const params = new URLSearchParams();
    for (const [k, v] of Object.entries(init.form)) params.append(k, v);
    body = params.toString();
    if (!Object.keys(headers).some((k) => k.toLowerCase() === 'content-type')) {
      headers['Content-Type'] = 'application/x-www-form-urlencoded; charset=UTF-8';
    }
  }
  if (init.jar) {
    const cookie = init.jar.header(init.url);
    if (cookie && !Object.keys(headers).some((k) => k.toLowerCase() === 'cookie')) {
      headers.Cookie = cookie;
    }
  }
  const opts: HttpRequestOptions = {
    method: init.method.toUpperCase(),
    url: init.url,
    headers,
    body,
    timeoutMs: init.timeoutMs ?? DEFAULT_TIMEOUT,
    followRedirects: init.followRedirects !== false,
  };
  const res: HttpResponse = await nativeHttp(opts);
  const text = decodeBody(res);
  const bytes = decodeBodyBytes(res);
  if (init.jar) {
    const finalUrl = res.finalUrl || init.url;
    if (res.setCookies.length) {
      init.jar.save(finalUrl, res.setCookies);
      if (res.headers.location) {
        try {
          init.jar.save(new URL(res.headers.location, finalUrl).toString(), res.setCookies);
        } catch {
          // ignore
        }
      }
    }
  }
  return {
    status: res.status,
    finalUrl: res.finalUrl || init.url,
    headers: res.headers ?? {},
    setCookies: res.setCookies ?? [],
    text,
    bytes,
    networkError: res.networkError,
    timedOut: res.timedOut,
  };
}
