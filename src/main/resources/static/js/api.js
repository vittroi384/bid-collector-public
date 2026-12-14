// 서버 부르기. 바꾸기 요청에는 CSRF 토큰(쿠키 XSRF-TOKEN)을 머리 X-XSRF-TOKEN 에 싣는다.
export class ApiError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}

export function csrfToken() {
  const c = document.cookie.split('; ').find(x => x.startsWith('XSRF-TOKEN='));
  return c ? decodeURIComponent(c.slice('XSRF-TOKEN='.length)) : '';
}

export async function api(path, { method = 'GET', body, form } = {}) {
  const headers = { Accept: 'application/json' };
  let payload;
  if (method !== 'GET') headers['X-XSRF-TOKEN'] = csrfToken();
  if (form) {
    payload = new URLSearchParams(form);
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }
  let res;
  try {
    res = await fetch(path, { method, headers, body: payload, credentials: 'same-origin' });
  } catch {
    throw new ApiError(0, '서버에 닿지 않아요. 인터넷 연결을 확인해 주세요');
  }
  if (res.status === 401 && !path.startsWith('/login')) {
    location.href = '/login.html?next=' + encodeURIComponent(location.hash || '');
    throw new ApiError(401, '로그인이 필요해요');
  }
  if (res.status === 204) return null;
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { /* 본문이 JSON 이 아님 */ }
  if (!res.ok) {
    const msg = (data && data.message) || (res.status === 403 ? '권한이 없거나 화면이 오래됐어요. 새로고침해 주세요' : '잠시 뒤 다시 해 주세요');
    throw new ApiError(res.status, msg);
  }
  return data;
}

export function qs(params) {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v === undefined || v === null || v === '' || v === false) continue;
    if (Array.isArray(v)) v.forEach(x => p.append(k, x));
    else p.append(k, v);
  }
  const s = p.toString();
  return s ? '?' + s : '';
}
