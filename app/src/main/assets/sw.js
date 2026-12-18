/*
 * Earth Craft live update service worker.
 * Put this file beside index.html and loading-screen.png in the website root.
 */
'use strict';

self.addEventListener('install', event => {
  event.waitUntil(self.skipWaiting());
});

self.addEventListener('activate', event => {
  event.waitUntil(self.clients.claim());
});

self.addEventListener('fetch', event => {
  const request = event.request;
  if (request.method !== 'GET') return;

  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;

  const isLoadingImage = /(?:^|\/)loading-screen\.png$/i.test(url.pathname);
  const isHtmlPage = request.mode === 'navigate' ||
                     /(?:^|\/)index\.html$/i.test(url.pathname);

  // Always fetch the current image from the server. The page adds a unique
  // query value and displays the returned bytes directly as a Blob URL.
  if (isLoadingImage) {
    event.respondWith(
      fetch(url.href, {
        method: 'GET',
        cache: 'no-store',
        credentials: 'same-origin',
        redirect: 'follow',
        headers: {
          'Cache-Control': 'no-cache, no-store, max-age=0',
          'Pragma': 'no-cache'
        }
      })
    );
    return;
  }

  // Keep the existing live-update behavior for the game page.
  if (isHtmlPage) {
    event.respondWith(
      fetch(url.href, {
        method: 'GET',
        cache: 'no-store',
        credentials: 'same-origin',
        redirect: 'follow',
        headers: {
          'Cache-Control': 'no-cache, no-store, max-age=0',
          'Pragma': 'no-cache'
        }
      }).catch(() => new Response(
        '<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Earth Craft</title><main style="font:16px sans-serif;padding:2em;text-align:center"><h2>الاتصال بالإنترنت مطلوب</h2><p>تعذّر تحميل أحدث نسخة من اللعبة. أعد الاتصال ثم أعد فتحها.</p></main>',
        {
          status: 503,
          headers: {
            'Content-Type': 'text/html; charset=utf-8',
            'Cache-Control': 'no-store'
          }
        }
      ))
    );
  }
});
