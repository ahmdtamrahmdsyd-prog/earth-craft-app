/* EarthCraft offline worker — ملف ثابت، لا تحتاج تعديله أبدًا.
   الفكرة: أي شيء تحمّله اللعبة (الصفحة، الصور، مكتبات three.js وFirebase) يُحفظ تلقائيًا.
   مع وجود إنترنت: يجلب أحدث نسخة من الاستضافة دائمًا (فتصل التحديثات فورًا).
   بدون إنترنت (أو إنترنت شديد البطء): يفتح آخر نسخة محفوظة على الجهاز. */
const CACHE = 'earthcraft-offline-v2';
const SLOW_MS = 4000;

self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', e => e.waitUntil((async () => {
  try {
    const keys = await caches.keys();
    await Promise.all(keys.filter(k => k !== CACHE).map(k => caches.delete(k)));
  } catch (err) {}
  await self.clients.claim();
})()));

// مفتاح التخزين: الصفحة الرئيسية بكل صيغها (/ أو /index.html أو مع ?refresh) تُحفظ تحت مفتاح واحد
function keyFor(url) {
  if (url.origin === location.origin) {
    const p = url.pathname;
    if (p.endsWith('/') || p.endsWith('/index.html')) return new URL('index.html', self.registration.scope).href;
    return url.origin + url.pathname + url.search;
  }
  return url.href;
}
const skip = url =>
  !/^https?:$/.test(url.protocol) ||
  url.searchParams.has('__earthcraft_check') ||          // فحص التحديث يذهب للشبكة مباشرة
  /(^|\.)firebaseio\.com$/.test(url.hostname) ||        // اللعب الأونلاين لا يمر من هنا
  url.hostname.endsWith('googleapis.com');

async function store(cache, key, res) {
  if (res && (res.ok || res.type === 'opaque')) { try { await cache.put(key, res.clone()); } catch (e) {} }
  return res;
}

// حفظ ما حمّلته الصفحة قبل أن يتحكم الـ worker (أول زيارة)
async function cacheUrls(urls) {
  const cache = await caches.open(CACHE);
  await Promise.all((urls || []).map(async u => {
    try {
      const url = new URL(u);
      if (skip(url)) return;
      const same = url.origin === location.origin;
      const res = await fetch(new Request(url.href, { mode: same ? 'same-origin' : 'no-cors', cache: 'reload' }));
      await store(cache, keyFor(url), res);
    } catch (e) {}
  }));
}
self.addEventListener('message', e => {
  if (e.data && e.data.type === 'cache-urls') e.waitUntil(cacheUrls(e.data.urls));
});

self.addEventListener('fetch', e => {
  const req = e.request;
  if (req.method !== 'GET' || req.headers.has('range')) return;
  const url = new URL(req.url);
  if (skip(url)) return;
  e.respondWith(networkFirst(req, url));
});

async function networkFirst(req, url) {
  const cache = await caches.open(CACHE);
  const key = keyFor(url);
  const cached = await cache.match(key);
  const same = url.origin === location.origin;
  const request = req.mode === 'navigate'
    ? new Request(req.url, { cache: 'no-store', credentials: 'same-origin' })
    : same ? new Request(req, { cache: 'no-cache' }) : req;
  const net = fetch(request).then(res => {
    if (res.status >= 500 && cached) return cached;
    return store(cache, key, res);
  });
  if (!cached) return net;                                   // لا توجد نسخة محفوظة: انتظر الشبكة
  return Promise.race([
    net.catch(() => cached),                                 // بدون إنترنت: النسخة المحفوظة
    new Promise(r => setTimeout(() => r(cached), SLOW_MS))   // إنترنت بطيء: النسخة المحفوظة (والتحديث يكتمل بالخلفية)
  ]);
}
