(()=>{
  const admin=!!document.getElementById('business');
  const tokenKey=admin?'bikeRentalAdminToken':'bikeRentalUserToken';
  const stamp=tokenKey+'.activity';
  const idle=(admin?15:60)*60000;
  const token=()=>localStorage.getItem(tokenKey);
  const initial=token();
  function leave(){
    localStorage.removeItem(tokenKey);
    localStorage.removeItem(stamp);
    if(!admin)localStorage.removeItem('bikeRentalUserProfile');
    location.replace(admin?'account.html?mode=admin':'account.html');
  }
  if(initial){
    let expires=0;
    try{
      const encoded=initial.split('.')[1].replaceAll('-','+').replaceAll('_','/');
      expires=JSON.parse(atob(encoded)).exp*1000;
    }catch{}
    if(!localStorage.getItem(stamp))localStorage.setItem(stamp,Date.now());
    function check(event){
      if(token()!==initial){location.reload();return}
      const now=Date.now(),last=Number(localStorage.getItem(stamp));
      if(!expires||now>=expires||now-last>=idle)return leave();
      if(event?.isTrusted && ['pointerdown','keydown','scroll'].includes(event.type)&&now-last>3000)
        localStorage.setItem(stamp,now);
    }
    for(const name of ['pointerdown','keydown','scroll','pageshow','focus'])window.addEventListener(name,check,{passive:true});
    window.addEventListener('storage',e=>{if(e.key===tokenKey)check()});
    setInterval(check,15000);
    check();
  }
  const panel=document.getElementById('sessionPanel');
  if(!panel)return;
  const el=id=>document.getElementById(id);
  const message=el('sessionMessage');
  async function api(path,body){
    const res=await fetch(window.BIKE_RENTAL_CONFIG.API_BASE_URL+'/api/access/'+path,{
      cache:'no-store',headers:{Authorization:'Bearer '+token(),...(body?{'Content-Type':'application/json'}:{})},
      ...(body?{method:'POST',body:JSON.stringify(body)}:{})
    });
    if(res.status===401){leave();throw Error('Sign in again.')}
    if(!res.ok)throw Error(res.status===429?'Please wait a minute and retry.':'Check your details and try again.');
    const text=await res.text();
    return text?JSON.parse(text):null;
  }
  function fail(err){message.textContent=err.message}
  el('signOutEverywhere').onclick=async()=>{
    if(!confirm('Sign out on every device, including this one?'))return;
    try{await api('revoke',{});leave()}catch(e){fail(e)}
  };
  if(!initial)return;
  async function history(){
    const rows=await api('history');
    const list=el('sessionEvents');
    const failures=rows.filter(row=>!row.success && Date.now()-Date.parse(row.at)<600000);
    if(failures.length>=3){
      el('sessionWarning').hidden=false;
      el('sessionWarning').textContent='Security alert · Multiple failed sign-ins in the last 10 minutes. Review account activity.';
    }
    list.replaceChildren(...rows.map(row=>{
      const li=document.createElement('li');
      li.textContent=(row.success?'Signed in':'Failed attempt')+' · '+new Date(row.at).toLocaleString('en-IN',{timeZone:'Asia/Kolkata'})+' IST';
      return li;
    }));
    if(!rows.length)list.textContent='No recent sign-ins.';
  }
  history().catch(fail);
  if(!admin)return;
  api('admin/status').then(data=>{
    el('factorStatus').textContent=data.enabled?'Authenticator enabled':'Authenticator not set up';
    el('factorSetup').hidden=data.enabled;
  }).catch(fail);
  const canvas=el('factorQR');
  let setupTimer;
  function clearSetup(){
    clearTimeout(setupTimer);
    canvas.width=0;
    canvas.hidden=el('scanHint').hidden=true;
    el('factorVerify').reset();
    el('factorVerify').hidden=true;
    el('factorSecret').textContent=el('factorRecovery').textContent='';
  }
  window.addEventListener('pagehide',()=>{
    if(!el('factorVerify').hidden){
      clearSetup();
      el('factorSetup').hidden=false;
    }
  });
  function drawSetupQR(secret){
    const qr=window.qrcode(0,'M');
    qr.addData('otpauth://totp/BikeRental:Admin?secret='+encodeURIComponent(secret)+'&issuer=BikeRental&algorithm=SHA1&digits=6&period=30');
    qr.make();
    const size=qr.getModuleCount(), scale=8, margin=4;
    canvas.width=canvas.height=(size+2*margin)*scale;
    const ctx=canvas.getContext('2d');
    ctx.fillStyle='white';
    ctx.fillRect(0,0,canvas.width,canvas.height);
    ctx.fillStyle='black';
    for(let y=0;y<size;y++)for(let x=0;x<size;x++){
      if(qr.isDark(y,x))ctx.fillRect((x+margin)*scale,(y+margin)*scale,scale,scale);
    }
    canvas.hidden=el('scanHint').hidden=false;
  }
  el('factorSetup').onsubmit=async event=>{
    event.preventDefault();
    const form=event.target, password=form.elements.password.value;
    form.reset();form.querySelector('button').disabled=true;
    try{
      const data=await api('admin/setup',{password});
      form.hidden=true;
      try{drawSetupQR(data.secret)}catch{canvas.width=0} // Manual entry remains available.
      el('factorSecret').textContent=data.secret;
      el('factorRecovery').textContent=data.recovery;
      el('factorVerify').hidden=false;
      message.textContent='';
      setupTimer=setTimeout(()=>{clearSetup();form.hidden=false},600000);
    }catch(e){fail(e)}
    finally{form.querySelector('button').disabled=false}
  };
  el('factorVerify').onsubmit=async event=>{
    event.preventDefault();
    try{
      await api('admin/confirm',{code:event.target.elements.code.value.trim()});
      clearSetup();
      alert('Authenticator enabled. Sign in with the next code.');
      leave();
    }catch(e){fail(e)}
  };
})();
