// 사용자 관리(관리자): 계정 만들기, 켜기·끄기, 역할, 비밀번호 바꾸기.
import { api } from '../api.js';
import { h, icon, toast, initials, openPanel, pageHead } from '../ui.js';

export async function render(root, ctx) {
  root.append(pageHead('사용자', '영업팀 계정을 만들고 끌 수 있어요. 끈 계정은 바로 로그인할 수 없어요', h('button', { class: 'btn primary', onclick: openCreate }, icon('user-plus', 'sm'), '계정 만들기')));
  const listCard = h('section', { class: 'card' });
  root.append(listCard);

  async function patch(u, body, msg) {
    try { await api('/api/users/' + u.id, { method: 'PATCH', body }); toast(msg); load(); } catch (e) { toast(e.message, 'err'); load(); }
  }

  function openPassword(u) {
    const pw = h('input', { class: 'input', type: 'password', id: 'npw', autocomplete: 'new-password', minlength: 8 });
    const p = openPanel(`${u.displayName} 비밀번호 바꾸기`, h('div', { class: 'section' },
      h('div', { class: 'field' }, h('label', { for: 'npw' }, '새 비밀번호(8자 이상)'), pw),
      h('button', { class: 'btn primary lg block', onclick: async () => {
        if (pw.value.length < 8) { toast('비밀번호는 8자 이상이에요', 'err'); pw.focus(); return; }
        await patch(u, { password: pw.value }, '비밀번호를 바꿨어요');
        p.close();
      } }, '바꾸기')));
  }

  function openCreate() {
    const f = {
      username: h('input', { class: 'input', id: 'cu', autocomplete: 'off', autocapitalize: 'off', spellcheck: 'false', placeholder: '영문·숫자 3자 이상' }),
      displayName: h('input', { class: 'input', id: 'cn', placeholder: '화면에 보일 이름' }),
      password: h('input', { class: 'input', id: 'cp', type: 'password', autocomplete: 'new-password', placeholder: '8자 이상' }),
      role: h('select', { class: 'select', id: 'cr' }, h('option', { value: 'MEMBER' }, '영업팀'), h('option', { value: 'ADMIN' }, '관리자')),
    };
    const err = h('p', { class: 'err', role: 'alert', style: { color: 'var(--red)', fontSize: '14px' } });
    const p = openPanel('계정 만들기', h('div', { class: 'section' },
      h('div', { class: 'field' }, h('label', { for: 'cu' }, '아이디'), f.username),
      h('div', { class: 'field' }, h('label', { for: 'cn' }, '이름'), f.displayName),
      h('div', { class: 'field' }, h('label', { for: 'cp' }, '처음 비밀번호'), f.password),
      h('div', { class: 'field' }, h('label', { for: 'cr' }, '역할'), f.role),
      err,
      h('button', { class: 'btn primary lg block', onclick: async () => {
        err.textContent = '';
        try {
          await api('/api/users', { method: 'POST', body: { username: f.username.value.trim(), displayName: f.displayName.value.trim(), password: f.password.value, role: f.role.value } });
          toast('계정을 만들었어요. 아이디와 비밀번호를 직접 전해 주세요');
          p.close(); load();
        } catch (e) { err.textContent = e.message; }
      } }, '만들기')));
  }

  async function load() {
    let users;
    try { users = await api('/api/users'); } catch (e) { toast(e.message, 'err'); return; }
    listCard.replaceChildren(...users.map(u => {
      const self = u.id === ctx.me.id;
      return h('div', { class: 'user-row' },
        h('span', { class: 'avatar' }, initials(u.displayName)),
        h('div', { style: { minWidth: 0 } },
          h('div', { class: 'name' }, u.displayName, self ? h('span', { class: 'muted', style: { fontWeight: 500 } }, ' (나)') : ''),
          h('div', { class: 'muted', style: { fontSize: '13px' } }, u.username, ' · ', u.role === 'ADMIN' ? '관리자' : '영업팀', u.active ? '' : ' · 꺼짐')),
        h('div', { class: 'acts' },
          h('select', { class: 'select', style: { width: 'auto', minHeight: '36px' }, 'aria-label': `${u.displayName} 역할`, disabled: self,
            onchange: e => patch(u, { role: e.target.value }, '역할을 바꿨어요') },
            h('option', { value: 'MEMBER', selected: u.role === 'MEMBER' }, '영업팀'), h('option', { value: 'ADMIN', selected: u.role === 'ADMIN' }, '관리자')),
          h('button', { class: 'btn sm', onclick: () => openPassword(u) }, icon('lock', 'sm'), '비밀번호'),
          h('button', { class: 'switch', role: 'switch', 'aria-checked': String(u.active), 'aria-label': `${u.displayName} 계정 사용`, disabled: self,
            onclick: () => patch(u, { active: !u.active }, u.active ? '계정을 껐어요' : '계정을 켰어요') })));
    }));
  }

  await load();
  return () => document.querySelectorAll('.panel, .scrim').forEach(x => x.remove());
}
