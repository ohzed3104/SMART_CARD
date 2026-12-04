export const API_BASE = import.meta.env.VITE_API_URL || 'http://localhost:8081';
export const API_HOST = API_BASE.replace(/^https?:\/\//, '');

let currentToken = '';

export function setAuthToken(token: string) {
  currentToken = token;
}

export class NetworkError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'NetworkError';
  }
}

export async function api<T>(path: string, method: 'GET' | 'POST' = 'GET', body?: unknown): Promise<T> {
  const headers: Record<string, string> = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (currentToken) headers['X-Session-Token'] = currentToken;

  let response: Response;
  try {
    response = await fetch(API_BASE + path, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new NetworkError(`Không kết nối được tới backend (${API_HOST})`);
  }

  const contentType = response.headers.get('content-type') || '';
  let data: unknown = null;
  if (contentType.includes('application/json')) {
    try {
      data = await response.json();
    } catch {
      data = null;
    }
  }

  if (!response.ok) {
    const msg =
      data && typeof data === 'object' && 'error' in data && typeof (data as { error: unknown }).error === 'string'
        ? (data as { error: string }).error
        : `Lỗi máy chủ (HTTP ${response.status})`;
    throw new Error(msg);
  }

  if (data === null) throw new Error('Phản hồi từ backend không đúng định dạng JSON');
  return data as T;
}

export function cardPhotoUrl(cardId: string, version: number): string {
  return `${API_BASE}/api/card/photo?cardId=${encodeURIComponent(cardId)}&v=${version}`;
}
