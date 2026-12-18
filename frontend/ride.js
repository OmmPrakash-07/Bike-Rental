// Fleet tools. Saved IDs stay on this device. No account or receipt data is persisted.
const rides = (() => {
  const saved = new Set(), compare = new Set();
  try {
    const ids = JSON.parse(localStorage.getItem('ride.saved') || '[]');
    if (Array.isArray(ids)) ids.filter(Number.isSafeInteger).forEach(id => saved.add(id));
  } catch {}
  const byId = id => document.getElementById(id);
  const dialog = byId('rideDialog');
  let reviews = [], onlySaved = false;
  function open(title, content) {
    byId('rideTitle').textContent = title;
    byId('ridePanel').innerHTML = content;
    if (!dialog.open) dialog.showModal();
  }
  function summary(id) {
    if (!reviews) return 'Reviews unavailable';
    const list = reviews.filter(r => r.bikeId === id);
    if (!list.length) return 'No reviews yet';
    return '★ ' + (list.reduce((n,r)=>n+r.rating,0)/list.length).toFixed(1) + ' ('+list.length+')';
  }
  let reviewExpiry=0;
  async function refresh(force=false) {
    if(!force && reviews && Date.now()<reviewExpiry){update();return;}
    try {
      const response = await fetch(BOOKING_API+'/reviews',{cache:'no-store'});
      if (!response.ok) throw Error();
      reviews = await response.json();
      if (!Array.isArray(reviews)) reviews = null;
      else reviewExpiry=Date.now()+60000;
    } catch { reviews = null; }
    update();
  }
  function update() {
    if(!byId('savedOnly'))return;
    byId('savedOnly').textContent = '♡ Saved ('+bikes.filter(b=>saved.has(b.id)).length+')';
    byId('savedOnly').setAttribute('aria-pressed',onlySaved);
    byId('compareNow').textContent = 'Compare ('+compare.size+'/3)';
    byId('compareNow').disabled = !compare.size;
    document.querySelectorAll('[data-ride]').forEach(el=>{
      const id = Number(el.dataset.ride);
      if(el.dataset.action==='reviews') { el.textContent=summary(id); return; }
      const heart = el.dataset.action==='save';
      const active = (heart?saved:compare).has(id);
      el.setAttribute('aria-pressed',active);
      el.textContent = heart ? (active?'♥ Saved':'♡ Save') : (active?'✓ Compare':'+ Compare');
    });
  }
  function comparison() {
    const items = bikes.filter(b=>compare.has(b.id));
    if (!items.length) return dialog.close();
    const price = n=>Number(n)>0?'₹'+Number(n).toLocaleString('en-IN'):'—';
    const fields = [['Vehicle',b=>b.name],['Daily',b=>price(b.pricePerDay)],['Hourly',b=>price(b.pricePerHour)],
      ['2 days',b=>price(2*b.pricePerDay)],['3 days',b=>price(3*b.pricePerDay)],['Type',b=>b.type],['Fuel',b=>b.fuelType],['Year',b=>b.modelYear],['Rating',b=>summary(b.id)],
      ['Availability',b=>b.available?'Available':'Unavailable']];
    open('Compare rides','<p>Daily estimates exclude discounts, deposits and late fees.</p><div class="ride-scroll"><table>'+fields.map(([label,get])=>
      '<tr><th scope="row">'+label+'</th>'+items.map(b=>'<td>'+escapeHtml(get(b)||'—')+'</td>').join('')+'</tr>').join('')+
      '<tr><th>Selection</th>'+items.map(b=>'<td><button class="ride-btn" data-remove="'+b.id+'">Remove</button></td>').join('')+'</tr></table></div>'+
      (items.length===1?'<p>Close this panel and select another vehicle to compare.</p>':''));
  }
  if(byId('savedOnly'))byId('savedOnly').onclick=()=>{onlySaved=!onlySaved;renderBikes()};
  if(byId('compareNow'))byId('compareNow').onclick=comparison;
  byId('rideClose').onclick=()=>dialog.close();
  byId('bikeContainer')?.addEventListener('click',e=>{
    const btn=e.target.closest('[data-ride]');
    if (!btn) return;
    const id=Number(btn.dataset.ride), action=btn.dataset.action;
    if(action==='reviews'){
      const list=reviews?.filter(r=>r.bikeId===id)||[];
      open('Rider reviews', '<p>'+escapeHtml(bikes.find(b=>b.id===id)?.name)+' · '+summary(id)+'</p>'+
        list.map(r=>'<article><strong>'+r.rating+' / 5 · Verified ride</strong><p>'+escapeHtml(r.comment)+'</p></article>').join(''));
      return;
    }
    const set=action==='save'?saved:compare;
    if(set.has(id)) set.delete(id);
    else if(set===compare && set.size>=3) return showToast('Remove a ride before adding another.','error');
    else set.add(id);
    if(set===saved) {
      try { localStorage.setItem('ride.saved',JSON.stringify([...saved])); }
      catch {showToast('Saved for this visit only.','error')}
      if(onlySaved) renderBikes();
      rideDashboard.update();
    }
    update();
  });
  dialog.addEventListener('click',e=>{
    if(e.target.dataset.remove){compare.delete(Number(e.target.dataset.remove));update();comparison()}
  });
  function review(id) {
    open('Rate your ride',`<form id="rideReview"><label>Rating
      <select required name="rating"><option value="">Choose stars</option>
      ${[5,4,3,2,1].map(i=>'<option value="'+i+'">'+'★'.repeat(i)+' · '+i+'/5</option>').join('')}</select></label>
      <label>Public review (optional)<textarea name="comment" maxlength="500" rows="4" placeholder="How was the ride?"></textarea></label>
      <p>Leave out personal details. You can submit once per ride.</p>
      <button class="ride-btn">Publish review</button><p role="alert"></p></form>`);
    byId('rideReview').onsubmit=async e=>{
      e.preventDefault();
      const form=e.target, button=form.querySelector('button');
      button.disabled=true;
      try {
        const res=await authFetch(BOOKING_API+'/'+id+'/review',{method:'POST',headers:{'Content-Type':'application/json'},
          body:JSON.stringify({rating:Number(form.elements.rating.value),comment:form.elements.comment.value.trim()})});
        if(!res.ok) throw Error(res.status===409?'Already reviewed or ride not finished.':await errorMessage(res));
        if(dialog.contains(form)) dialog.close();
        showToast('Review published');
        await Promise.all([refresh(true),loadMyBookings()]);
      } catch(err){form.querySelector('[role=alert]').textContent=err.message;button.disabled=false}
    };
  }
  function finishedRide(b) {
    const finished=b.status==='COMPLETED'||(b.status==='APPROVED'&&b.paidAt&&!b.pickedUpAt&&Date.parse(b.endDateTime+'+05:30')<=Date.now());
    return finished;
  }
  function canReview(b){return !!b.bikeId && !b.rideRating && finishedRide(b)}
  function actions(b){
    const finished=finishedRide(b);
    return explore.timeline(b)+'<div class="ride-tools">'+
      ((finished||['EXPIRED','CANCELLED','REJECTED'].includes(b.status))&&b.bikeId?'<button class="ride-btn" type="button" onclick="openBookingModal('+Number(b.bikeId)+')">Book again</button>':'')+
      (b.rideRating?'★ '+Number(b.rideRating)+'/5':canReview(b)?'<button class="ride-btn" onclick="rides.review('+Number(b.id)+')">Rate ride</button>':'')+
      '<button class="ride-btn" onclick="downloadBooking('+Number(b.id)+',this)">'+(b.paidAt?'Invoice PDF':'Booking PDF')+'</button></div>';
  }
  return {isSaved:id=>saved.has(id),canReview,reset:()=>{onlySaved=false},actions, review,refresh,update, matches:id=>!onlySaved||saved.has(id),sync(){
    for(const id of compare) if(!bikes.some(b=>b.id===id)) compare.delete(id);
    update();
  }};
})();
