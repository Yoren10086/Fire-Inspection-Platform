const tokenKey = 'nfcc.session';

export const roleLabels = {
  admin: '消防管理岗',
  inspector: '检查员',
  repairer: '整改员',
  repairReviewer: '整改员兼复验员',
  reviewer: '复验员',
  signer: '消防安全责任人',
  contact: '接报员',
  pending: '待授权',
};

const permissions = {
  admin: ['manage', 'publish', 'assign', 'review', 'sign', 'report', 'receive'],
  inspector: ['report'],
  repairer: ['repair', 'report'],
  repairReviewer: ['repair', 'review', 'report'],
  reviewer: ['review', 'report'],
  signer: ['sign'],
  contact: ['receive'],
};

export const hasSite = (account, place) => account?.sites?.some(site => site === '*' || site === place) ?? false;
export const permitted = (account, permission) => permissions[account?.role]?.includes(permission) ?? false;
export const may = (account, permission, place) => hasSite(account, place) && permitted(account, permission);
export const getToken = () => sessionStorage.getItem(tokenKey) || localStorage.getItem(tokenKey);

export function setToken(token, remember = false) {
  sessionStorage.removeItem(tokenKey);
  localStorage.removeItem(tokenKey);
  if (token) (remember ? localStorage : sessionStorage).setItem(tokenKey, token);
}

export function go(path) {
  window.location.hash = path;
}

export function pathFor(path, values = {}) {
  const query = new URLSearchParams(Object.entries(values).filter(([, value]) => value !== '' && value != null && value !== false));
  return query.size ? `${path}?${query}` : path;
}

const dateTime = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
});

export function when(value) {
  return value ? dateTime.format(new Date(value)) : '—';
}

export async function uploadPhoto(file, path = '/attachments') {
  if (file.size > 10 * 1024 * 1024) throw new Error('单张照片不能超过 10 MB。');
  const body = new FormData();
  body.append('file', file);
  return api(path, { method: 'POST', body });
}

export async function api(path, { method = 'GET', body } = {}) {
  const headers = new Headers({ Accept: 'application/json' });
  const token = getToken();
  if (token) headers.set('Authorization', `Bearer ${token}`);
  if (body !== undefined && !(body instanceof FormData)) {
    headers.set('Content-Type', 'application/json');
    body = JSON.stringify(body);
  }
  const response = await fetch(`/api${path}`, { method, headers, body });
  const result = response.headers.get('Content-Type')?.includes('json') ? await response.json() : null;
  if (!response.ok) {
    const error = new Error(result?.message || result?.detail || `请求失败（${response.status}）`);
    error.status = response.status;
    if (response.status === 401 && token && token === getToken() && !['/auth/login', '/auth/demo'].includes(path)) {
      setToken(null);
      window.dispatchEvent(new Event('nfcc:session-expired'));
    }
    throw error;
  }
  return result;
}
