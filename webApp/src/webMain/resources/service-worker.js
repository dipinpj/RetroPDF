importScripts("./offline-assets.js");

const scope = self.registration.scope;
const cachePrefix = `pdf-toolkit:${scope}:`;
const cacheName = cachePrefix + self.OFFLINE_VERSION;
const offlineUrls = new Set(self.OFFLINE_ASSETS.map(path => new URL(path, scope).href));
const indexUrl = new URL("index.html", scope).href;

self.addEventListener("install", event => {
    event.waitUntil((async () => {
        const cache = await caches.open(cacheName);
        await cache.addAll([...offlineUrls].map(url => new Request(url, { cache: "reload" })));
        // Activate only after the complete release is cached. Existing tabs can
        // load it on refresh without waiting for every other tab to close.
        await self.skipWaiting();
    })());
});

self.addEventListener("activate", event => {
    event.waitUntil((async () => {
        const keys = await caches.keys();
        await Promise.all(keys.filter(key => key.startsWith(cachePrefix) && key !== cacheName)
            .map(key => caches.delete(key)));
        await self.clients.claim();
    })());
});

self.addEventListener("fetch", event => {
    const request = event.request;
    if (request.method !== "GET") return;
    const url = new URL(request.url);
    const root = new URL(scope);
    const home = request.mode === "navigate" && url.origin === root.origin &&
        (url.pathname === root.pathname || url.pathname === new URL(indexUrl).pathname);
    if (!home && !offlineUrls.has(request.url)) return;
    event.respondWith((async () => {
        const cache = await caches.open(cacheName);
        return await cache.match(home ? indexUrl : request.url) ?? fetch(request);
    })());
});
