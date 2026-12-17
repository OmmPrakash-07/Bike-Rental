const CACHE='bikerental-offline-v1';
self.addEventListener('install',event=>{
  event.waitUntil(caches.open(CACHE).then(cache=>cache.add('/offline.html')));
});
self.addEventListener('activate',event=>{
  event.waitUntil((async()=>{
    for(const name of await caches.keys()){
      if(name.startsWith('bikerental-offline-')&&name!==CACHE)await caches.delete(name);
    }
    await self.clients.claim();
  })());
});
self.addEventListener('fetch',event=>{
  const req=event.request;
  if(req.mode!=='navigate'||req.method!=='GET'||new URL(req.url).origin!==location.origin)return;
  event.respondWith(fetch(req).catch(async()=>{
    const cache=await caches.open(CACHE);
    return await cache.match('/offline.html')||Response.error();
  }));
});
self.addEventListener('push',event=>{
  event.waitUntil(self.registration.showNotification('BikeRental',{
    body:'Your booking has an update. Open My Bookings to check.',
    icon:'/ride-192.png',tag:'ride-update'
  }));
});
self.addEventListener('notificationclick',event=>{
  event.notification.close();
  event.waitUntil(self.clients.openWindow('/vehicles.html#my-bookings'));
});
