const opsPanel = (() => {
  const el=id=>document.getElementById(id);
  async function manage(path,body) {
    const result=await adminFetch(BOOKING_API+'/manage/'+path,body?{
      method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)
    }:{cache:'no-store'});
    if(result.status===409)throw Error('Resolve active or upcoming reservations first.');
    if(!result.ok)throw Error(await errorMessage(result));
    return result.json();
  }
  function fleet(){
    const select=el('serviceBike'),previous=select.value;
    select.replaceChildren(new Option('Choose vehicle',''),...bikesCache.map(b=>
      new Option('#'+b.id+' · '+b.name+(b.maintenance?' · In maintenance':''),b.id)));
    select.value=previous;
    select.onchange=()=>{
      const bike=bikesCache.find(b=>b.id===Number(select.value));
      el('serviceToggle').disabled=!bike;
      el('serviceToggle').textContent=bike?.maintenance?'Finish maintenance':'Start maintenance';
    };
    select.onchange();
  }
  el('serviceToggle').onclick=async e=>{
    const bike=bikesCache.find(b=>b.id===Number(el('serviceBike').value));
    if(!bike||!confirm(e.target.textContent+' for '+bike.name+'?'))return;
    const button=e.target;
    button.disabled=true;
    try{
      await manage('maintenance/'+bike.id,{enabled:!bike.maintenance});
      await loadBikes();
      showToast('Maintenance status updated.');
    }catch(err){showToast(err.message,'error')}
    finally{el('serviceBike').onchange()}
  };
  let deals=[];
  async function refresh(){
    const list=el('couponList');
    try {
      deals=await manage('coupons');
      list.replaceChildren();
      if(!deals.length)list.textContent='No coupons created.';
      for(const c of deals){
        const row=document.createElement('div'),btn=document.createElement('button');
        row.className='ops-row';
        const expired=c.expiresOn<today();
        row.append(c.code+' · '+c.percentOff+'% · '+c.expiresOn+(expired?' · Expired':c.enabled?' · Active':' · Off'));
        btn.type='button';btn.className='secondary-btn compact-btn';
        btn.textContent=c.enabled?'Disable':'Enable';
        btn.disabled=expired&&!c.enabled;
        btn.onclick=()=>save({...c,enabled:!c.enabled},btn);
        row.append(btn);list.append(row);
      }
    }catch{list.textContent='Could not load coupons. Refresh to retry.'}
  }
  const today=()=>new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Kolkata'}).format(new Date());
  async function save(c,button){
    button.disabled=true;
    try{
      await manage('coupons',c);
      showToast('Coupon saved.');
      await refresh();
    }catch(err){showToast(err.message,'error')}
    finally{button.disabled=false}
  }
  el('couponUntil').min=today();
  el('couponAdmin').onsubmit=async e=>{
    e.preventDefault();
    const code=el('adminCode').value.trim().toUpperCase();
    if(deals.some(c=>c.code===code)&&!confirm('Replace and activate '+code+'?'))return;
    await save({code,percentOff:Number(el('adminPercent').value),expiresOn:el('couponUntil').value,enabled:true},el('createDeal'));
  };
  return {fleet,refresh};
})();
