(()=>{
  if('serviceWorker' in navigator) {
    window.addEventListener('load',()=>navigator.serviceWorker.register('/sw.js').catch(()=>{}));
  }
  const button=document.querySelector('[data-install]');
  if(!button||matchMedia('(display-mode: standalone)').matches||navigator.standalone)return;
  let prompt;
  window.addEventListener('beforeinstallprompt',e=>{
    e.preventDefault();prompt=e;
    button.textContent='Install BikeRental';
  });
  window.addEventListener('appinstalled',()=>{button.hidden=true;prompt=null});
  button.hidden=false;
  button.onclick=async()=>{
    if(prompt){
      const event=prompt;prompt=null;
      try{await event.prompt();await event.userChoice;return}catch{}
      finally{button.textContent='Install options'}
    }
    document.getElementById('installGuide').showModal();
  };
})();
