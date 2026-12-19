import axios from 'axios';

const getApiBaseUrl = (): string => {
  let url = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api/v1').trim().replace(/\/+$/, '');
  if (!url.endsWith('/api/v1')) {
    url = `${url}/api/v1`;
  }
  return url;
};

export const API_BASE_URL = getApiBaseUrl();
export const BACKEND_URL = API_BASE_URL.replace(/\/api\/v1\/?$/, '');

export const getImageUrl = (url?: string | null): string => {
  if (!url) return '';
  if (url.startsWith('http://') || url.startsWith('https://') || url.startsWith('data:')) return url;
  return `${BACKEND_URL}${url.startsWith('/') ? '' : '/'}${url}`;
};

const API = axios.create({
  baseURL: API_BASE_URL,
  timeout: 120000, // 120s timeout to accommodate cloud host cold starts (e.g. Render spin-up)
});

const retryCounts = new WeakMap<object, number>();

API.interceptors.request.use((req) => {
  const token = localStorage.getItem('token');
  if (token) {
    req.headers.Authorization = `Bearer ${token}`;
  }
  return req;
});

API.interceptors.response.use(
  (response) => {
    if (localStorage.getItem('userBlocked')) {
      localStorage.removeItem('userBlocked');
      window.dispatchEvent(new Event('userUnblocked'));
    }
    return response;
  },
  async (error) => {
    const config = error.config;
    const status = error.response?.status;
    const message = error.response?.data?.message || '';
    const reqUrl = config?.url || '';

    const isTimeoutOrNetworkError =
      error.code === 'ECONNABORTED' ||
      !error.response ||
      status === 429 ||
      status === 502 ||
      status === 503 ||
      status === 504 ||
      (error.message && error.message.toLowerCase().includes('timeout'));

    // Retry GET requests or /public/ping if cold-start network error / 429 / 502 / timeout occurs
    const retryCount = config ? (retryCounts.get(config) ?? 0) : 0;
    const isPing = reqUrl.includes('/public/ping');
    const maxRetries = isPing ? 10 : 3;
    if (isTimeoutOrNetworkError && config && retryCount < maxRetries && (config.method === 'get' || isPing)) {
      retryCounts.set(config, retryCount + 1);
      const delay = status === 429 ? 4000 : 3000;
      await new Promise((res) => setTimeout(res, delay));
      return API(config);
    }

    // Handle timeout / rate limit / connection abort errors gracefully
    if (isTimeoutOrNetworkError) {
      if (status === 429) {
        error.message = 'Too many requests. Please wait a few seconds before retrying.';
      } else {
        error.message = 'Server request timed out. The backend service may be waking up from sleep. Please try again in a few seconds.';
      }
    }

    // Ignore 401/403 handling for /auth/ endpoints (login, register, forgot-password)
    if ((status === 401 || status === 403) && !reqUrl.includes('/auth/')) {
      if (message.toLowerCase().includes('blocked') || message.toLowerCase().includes('locked')) {
        localStorage.setItem('userBlocked', 'true');
        window.dispatchEvent(new Event('userBlocked'));
        return Promise.reject(error);
      }

      // Only clear session & redirect to login on 401 (expired/deleted/invalid auth) or unauthenticated 403 with no custom backend reason
      const hasCustomForbiddenReason = status === 403 && Boolean(message && message.trim());
      if (hasCustomForbiddenReason) {
        return Promise.reject(error);
      }

      localStorage.removeItem('token');
      localStorage.removeItem('user');
      localStorage.removeItem('userBlocked');
      
      if (window.location.pathname !== '/login') {
        window.location.href = '/login';
      }
    }
    return Promise.reject(error);
  }
);

export const isColdStartError = (error: any): boolean => {
  const status = error?.response?.status;
  const message = error?.response?.data?.message || error?.message || '';
  return (
    error?.code === 'ECONNABORTED' ||
    !error?.response ||
    status === 502 ||
    status === 503 ||
    status === 504 ||
    status === 524 ||
    message.toLowerCase().includes('waking up') ||
    message.toLowerCase().includes('timed out') ||
    message.toLowerCase().includes('network error')
  );
};

export const pingBackend = async (maxAttempts = 15, delayMs = 3000): Promise<boolean> => {
  const attemptPing = async (remaining: number): Promise<boolean> => {
    try {
      await API.get('/public/ping', { timeout: 10000 });
      return true;
    } catch {
      if (remaining <= 1) return false;
      await new Promise((res) => setTimeout(res, delayMs));
      return attemptPing(remaining - 1);
    }
  };
  return attemptPing(maxAttempts);
};

// Trigger background server warmup ping on initial module load
if (typeof window !== 'undefined') {
  API.get('/public/ping').catch(() => {});
}

export default API;
