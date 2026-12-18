const schedule=(()=>{
  const el=id=>document.getElementById(id), date=el('scheduleDate'), panel=el('tripSchedule');
  const buttons=[...el('scheduleViews').children];
  const today=()=>new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Kolkata'}).format(new Date());
  let data=null, view=0, updated='';
  date.value=today();
  function render(){
    const rows=el('scheduleRows');
    rows.replaceChildren();
    if(!data){
      el('dueBadge').textContent='Refresh needed';
      el('scheduleInfo').textContent='Refresh to reload bookings.';
      return;
    }
    const events=[];
    for(const b of data){
      if(b.status!=='APPROVED'||b.returnedAt)continue;
      for(const [kind,stamp] of [[1,b.startDateTime],[2,b.endDateTime]]){
        if(!stamp || (kind===1 && b.pickedUpAt))continue;
        const ms=Date.parse(stamp+'+05:30');
        if(!Number.isFinite(ms))continue;
        events.push({b,kind,stamp,ms,late:kind===2 && b.pickedUpAt && ms<Date.now()});
      }
    }
    events.sort((a,b)=>a.ms-b.ms);
    const late=events.filter(e=>e.late);
    el('dueBadge').textContent=late.length?' · '+late.length+' overdue':'';
    const daily=events.filter(e=>e.stamp.startsWith(date.value||today()));
    const lists=[daily,daily.filter(e=>e.kind===1),daily.filter(e=>e.kind===2),late];
    buttons.forEach((btn,i)=>{
      btn.textContent=['All','Pickups','Returns','Overdue'][i]+' ('+lists[i].length+')';
      btn.setAttribute('aria-pressed',String(view===i));
    });
    el('scheduleInfo').textContent=(view===3?'Unreturned rides · All dates':'Approved bookings · '+(date.value||today()))+' · Updated '+updated+' IST';
    if(!lists[view].length)rows.textContent=view===3?'No overdue returns.':'Nothing scheduled for this view.';
    for(const {b,kind,stamp,late} of lists[view]){
      const row=document.createElement('article');
      const time=document.createElement('strong'), title=document.createElement('div'), status=document.createElement('span');
      time.textContent=(view===3?stamp.slice(0,10)+' ':'')+stamp.slice(11,16);
      title.textContent=b.bikeName+' · #'+b.id;
      status.className=late?'late':kind===2?'return':'';
      status.textContent=late?'Overdue':kind===1?(b.paidAt?'Pickup · Paid':'Pickup · Payment due'):b.pickedUpAt?'Return · On ride':'Return · Planned';
      row.append(time,title,status);
      rows.append(row);
    }
  }
  date.onchange=()=>{if(view===3)view=0;render()};
  el('scheduleToday').onclick=()=>{date.value=today();date.onchange()};
  el('scheduleReload').onclick=()=>loadBookings();
  buttons.forEach((btn,i)=>btn.onclick=()=>{view=i;render()});
  let refreshing=false;
  async function refreshSchedule(){
    if(!panel.open || document.hidden || refreshing || !adminToken())return;
    refreshing=true;
    const revision=bookingRevision;
    try{
      const res=await adminFetch(BOOKING_API,{cache:'no-store',signal:AbortSignal.timeout(20000)});
      if(!res.ok)throw Error();
      const list=await res.json();
      if(revision===bookingRevision)schedule.update(list);
    }catch{
      if(revision===bookingRevision){
        render();
        el('scheduleInfo').textContent+=' · Refresh failed. Data may be outdated.';
        el('dueBadge').textContent+=' · Offline';
      }
    }finally{refreshing=false;}
  }
  panel.addEventListener('toggle',()=>{render();refreshSchedule()});
  document.addEventListener('visibilitychange',refreshSchedule);
  setInterval(refreshSchedule,60000);
  return {update(value){
    data=value;
    updated=new Date().toLocaleTimeString('en-GB',{timeZone:'Asia/Kolkata',hour:'2-digit',minute:'2-digit'});
    render();
  }};
})();
