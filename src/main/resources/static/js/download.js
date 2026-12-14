// 파일 내려받기(엑셀·.ics). 로그인 세션으로 받아 오류면 해요체 메시지를 던지고, 성공하면 응답 헤더를 돌려준다.
import { ApiError } from './api.js';

function fileName(res, fallback) {
  const cd = res.headers.get('Content-Disposition') || '';
  const star = /filename\*=UTF-8''([^;]+)/i.exec(cd);
  if (star) { try { return decodeURIComponent(star[1]); } catch { /* 아래 이름 */ } }
  const plain = /filename="?([^";]+)"?/i.exec(cd);
  return plain ? plain[1] : fallback;
}

export async function download(url, fallback) {
  let res;
  try {
    res = await fetch(url, { credentials: 'same-origin' });
  } catch {
    throw new ApiError(0, '서버에 닿지 않아요. 인터넷 연결을 확인해 주세요');
  }
  if (res.status === 401) {
    location.href = '/login.html?next=' + encodeURIComponent(location.hash || '');
    throw new ApiError(401, '로그인이 필요해요');
  }
  if (!res.ok) {
    let msg = '';
    try { msg = (await res.json()).message; } catch { /* 본문이 JSON 이 아님 */ }
    throw new ApiError(res.status, msg || '파일을 만들지 못했어요. 잠시 뒤 다시 해 주세요');
  }
  const blob = await res.blob();
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = fileName(res, fallback);
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 10000);
  return res.headers;
}
