(()=>{
  const message=document.querySelector('#alertMessage');
  const toggle=document.querySelector('#alertToggle');
  const token=localStorage.getItem('bikeRentalUserToken');
  if(!token)return;
  if(!('serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window)){
    message.textContent='Push is unavailable here. On iPhone or iPad, open the installed Home Screen app.';
    return;
  }
  let registration, enabled=false;
  async function api(path,data){
    const response=await fetch(window.BIKE_RENTAL_CONFIG.API_BASE_URL+'/api/push/'+path,{
      cache:'no-store',method:data?'POST':'GET',
      headers:{Authorization:'Bearer '+token,...(data?{'Content-Type':'application/json'}:{})},
      body:data?JSON.stringify(data):undefined
    });
    if(!response.ok)throw Error('Could not update alerts. Check browser support or sign in again.');
    return response.json();
  }
  function state(on){
    enabled=on;
    message.textContent=on?'Alerts are on for this device.':'Alerts are off for this device.';
    toggle.textContent=on?'Turn off alerts':'Enable booking alerts';
    toggle.disabled=false;
  }
  function failed(e){message.textContent=e.message;toggle.disabled=!registration}
  async function start(){
    const reg=await navigator.serviceWorker.register('/sw.js');
    await navigator.serviceWorker.ready;
    registration=reg;
    const sub=await reg.pushManager.getSubscription();
    state(sub && (await api('device',{operation:'check',endpoint:sub.endpoint})).enabled);
  }
  toggle.onclick=async()=>{
    toggle.disabled=true;
    try{
      if(enabled){
        const sub=await registration.pushManager.getSubscription();
        if(sub){
          await api('device',{operation:'disable',endpoint:sub.endpoint});
          await sub.unsubscribe();
        }
        state(false);return;
      }
      if(await Notification.requestPermission()!=='granted')throw Error('Notifications are blocked. Check site permissions.');
      const {key}=await api('key');
      const bytes=Uint8Array.from(atob(key.replaceAll('-','+').replaceAll('_','/')),c=>c.charCodeAt(0));
      const previous=await registration.pushManager.getSubscription();
      if(previous)await previous.unsubscribe();
      const sub=await registration.pushManager.subscribe({userVisibleOnly:true,applicationServerKey:bytes});
      try{await api('device',{operation:'enable',endpoint:sub.endpoint})}
      catch(e){await sub.unsubscribe();throw e}
      state(true);
    }catch(e){failed(e)}
  };
  start().catch(failed);
})();
