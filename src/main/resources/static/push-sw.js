// Shows new mail while the site is closed (fragments/push-client.html). Kept
// apart from /sw.js, and under /push/ where no page is, so it never touches a
// request: that also makes it safe on localhost, see fragments/sw-register.html.
'use strict';

self.addEventListener('install', () => self.skipWaiting());

// Safari withdraws the permission of a site that stays silent on a push.
const mustShow = /safari/i.test(navigator.userAgent) && !/chrom|android/i.test(navigator.userAgent);

const pages = () => self.clients.matchAll({ type: 'window', includeUncontrolled: true });

self.addEventListener('push', (event) => {
  const note = event.data ? event.data.json() : { title: 'New message', body: '', url: '/chats', tag: 'new' };
  event.waitUntil(pages().then((open) => {
    // Someone looking at ConexusMail sees the message arrive there.
    if (!mustShow && note.tag !== 'test' && open.some((page) => page.focused)) return undefined;
    return self.registration.showNotification(note.title, {
      body: note.body,
      tag: note.tag,
      renotify: true,
      icon: '/icons/icon-192.png',
      data: { url: note.url, tag: note.tag }
    });
  }));
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const { url, tag } = event.notification.data;
  event.waitUntil(pages().then((open) => {
    const chats = open.find((page) => /^\/chats(\/(?!new)|$)/.test(new URL(page.url).pathname));
    if (!chats) return self.clients.openWindow(url);
    chats.postMessage({ openChat: url, tag: tag });
    return chats.focus();
  }));
});
