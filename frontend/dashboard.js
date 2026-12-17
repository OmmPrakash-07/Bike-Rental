// Booking data lives only in the signed-in page. Saved vehicles use the fleet's device list.
const rideDashboard = (() => {
  const root=document.getElementById('rideDashboard');
  const list=document.getElementById('myBookingsList');
  const money=new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR',minimumFractionDigits:0});
  const time=value=>Date.parse(value+'+05:30');
  const tabs=['All','Active','Upcoming','History','To review','Invoices','Saved'];
  let rows=[], selected='All', ready=false;
  function group(b){
    if(b.returnedAt || !['PENDING','APPROVED'].includes(b.status)) return 'History';
    if(b.pickedUpAt) return 'Active';
    return time(b.endDateTime)<=Date.now() ? 'History' : 'Upcoming';
  }
  function sort(a,b){
    const section=group(a);
    return tabs.indexOf(section)-tabs.indexOf(group(b)) ||
      (section==='History' ? time(b.endDateTime)-time(a.endDateTime) : time(a.startDateTime)-time(b.startDateTime)) ||
      Number(b.id)-Number(a.id);
  }
  function tick(){
    if(!ready || document.hidden) return;
    list.querySelectorAll('[data-due]').forEach(el=>{
      const delta=Number(el.dataset.due)-Date.now();
      const mins=Math.ceil(Math.abs(delta)/60000);
      el.textContent=(delta>0?'Return in ':'Overdue by ')+Math.floor(mins/60)+'h '+mins%60+'m · Due '+shopStamp(el.dataset.end);
    });
  }
  function update(){
    if(!ready) return;
    const saved=bikes.filter(b=>rides.isSaved(b.id));
    const matches=(b,key)=>key==='All'||key===group(b)||(key==='Invoices'&&b.paidAt)||
      (key==='To review'&&rides.canReview(b));
    root.querySelectorAll('[data-view]').forEach((btn,i)=>{
      const key=tabs[i];
      btn.textContent=key+' ('+(key==='Saved'?saved.length:rows.filter(b=>matches(b,key)).length)+')';
      btn.setAttribute('aria-pressed',String(key===selected));
    });
    let count=0;
    Array.from(list.children).forEach((card,i)=>{
      card.hidden=!matches(rows[i],selected);
      if(!card.hidden) count++;
    });
    list.hidden=!count;
    const extra=root.querySelector('.dashboard-extra');
    extra.replaceChildren();
    if(selected==='Saved'){
      extra.innerHTML='<p>Saved on this device</p>'+saved.map(b=>
        '<a href="vehicle.html?id='+Number(b.id)+'">'+escapeHtml(b.name)+' →</a>').join('');
      count=saved.length;
    }
    if(!count){
      const empty=document.createElement('p');
      empty.textContent=({'All':'No bookings yet. Choose a vehicle to get started.',Active:'No rides in progress.',Upcoming:'No upcoming pickups.',History:'No past bookings.',Invoices:'Invoices appear when payment is recorded.',Saved:'Use Save on a vehicle to find it here.','To review':'No rides waiting for a review.'})[selected];
      extra.append(empty);
    }
    tick();
  }
  function show(bookings){
    rows=bookings;
    ready=true;
    const completed=rows.filter(b=>b.status==='COMPLETED').length;
    const paid=rows.reduce((sum,b)=>sum+(b.paidAt?Number(b.totalAmount||0):0)+Number(b.lateFeeRupees||0),0);
    root.hidden=false;
    root.innerHTML=`<div class="dashboard-summary">
      <div>Bookings<strong>${rows.length}</strong></div>
      <div>Completed rides<strong>${completed}</strong></div>
      <div>Total spent<strong>${money.format(paid)}</strong></div></div>
      <p>Recorded rent and late fees only. Refundable deposits are excluded.</p>
      <div class="dashboard-tabs" role="group" aria-label="Booking views">${tabs.map(key=>'<button type="button" data-view="'+key+'"></button>').join('')}</div>
      <div class="dashboard-extra" role="status"></div>`;
    rows.forEach((b,i)=>{
      if(group(b)!=='Active'||!Number.isFinite(time(b.endDateTime)))return;
      const clock=document.createElement('div');
      clock.className='ride-clock';
      clock.dataset.due=time(b.endDateTime);
      clock.dataset.end=b.endDateTime;
      list.children[i].querySelector('h3').after(clock);
    });
    update();
  }
  root.onclick=e=>{
    const btn=e.target.closest('[data-view]');
    if(btn){selected=btn.dataset.view;update()}
  };
  function clear(reset=false){
    ready=false;
    rows=[];
    if(reset) selected='All';
    root.hidden=true;
    root.replaceChildren();
    list.hidden=false;
    list.replaceChildren();
  }
  setInterval(tick,15000);
  document.addEventListener('visibilitychange',tick);
  return {show,clear,sort,update};
})();
