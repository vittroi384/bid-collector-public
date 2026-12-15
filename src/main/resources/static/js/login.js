import { api, ApiError } from './api.js';

const form = document.getElementById('loginForm');
const err = document.getElementById('err');
const btn = document.getElementById('submit');

// 3D 는 늦게 불러 첫 화면(입력칸)이 먼저 뜨게
import('./three/scenes.js').then(m => m.loginHero(document.getElementById('hero'))).catch(() => {});

// 이 기기에 로그인이 유지돼 있으면(주소를 login.html 로 저장해 둔 경우) 바로 들어간다
const nextHash = () => { const n = new URLSearchParams(location.search).get('next') || ''; return n.startsWith('#') ? n : ''; };
fetch('/api/me', { headers: { Accept: 'application/json' }, credentials: 'same-origin' })
  .then(r => { if (r.ok) location.replace('/' + nextHash()); }).catch(() => {});

// CSRF 쿠키가 없을 수 있으니 한 번 받아 둔다(이 페이지 요청 때 이미 받음)
form.addEventListener('submit', async e => {
  e.preventDefault();
  err.textContent = '';
  const username = form.username.value.trim();
  const password = form.password.value;
  if (!username || !password) {
    err.textContent = '아이디와 비밀번호를 적어 주세요';
    (username ? form.password : form.username).focus();
    return;
  }
  btn.disabled = true;
  btn.textContent = '확인하고 있어요';
  try {
    const form2 = { username, password };
    if (document.getElementById('keep').checked) form2['remember-me'] = 'on';  // 서버 DeviceLoginService
    await api('/login', { method: 'POST', form: form2 });
    location.href = '/' + nextHash();
  } catch (e2) {
    err.textContent = e2 instanceof ApiError ? e2.message : '잠시 뒤 다시 해 주세요';
    if (e2.status === 403) err.textContent = '화면이 오래됐어요. 새로고침한 뒤 다시 해 주세요';
    btn.disabled = false;
    btn.textContent = '로그인';
    form.password.select();
  }
});
// 쓰던 중 로그인이 풀려 돌아온 경우(api.js 가 ?next= 를 붙임): 왜 여기 왔는지 한 줄
if (new URLSearchParams(location.search).has('next')) document.getElementById('again').hidden = false;
form.username.focus();
