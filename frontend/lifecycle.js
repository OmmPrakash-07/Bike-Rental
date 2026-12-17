// Rental timestamps are local to the shop in India.
function shopStamp(time) {
  return String(time || '').slice(0,16).replace('T',' ').replace(/[^0-9 :-]/g,'') + ' IST';
}

function tripHistory(b) {
  const rows=[];
  if (b.pendingUntil && b.status==='PENDING') rows.push('Approval deadline '+shopStamp(b.pendingUntil));
  if (b.pickedUpAt) rows.push('Picked up '+shopStamp(b.pickedUpAt));
  if (b.returnedAt) rows.push('Returned '+shopStamp(b.returnedAt), 'Late fee collected ₹'+Number(b.lateFeeRupees));
  if (b.depositRupees>0) rows.push('Deposit ₹'+Number(b.depositRupees)+(b.depositRefundedAt?' refunded '+shopStamp(b.depositRefundedAt):b.returnedAt?' · refund pending':' · held until return'));
  return rows.map(row=>'<small style="display:block;margin:6px 0">'+row+'</small>').join('');
}

function changeControls(b) {
  if(b.status!=='PENDING') return '';
  const today=localToday(), max=new Date(today);
  max.setUTCDate(max.getUTCDate()+90);
  return `<details class="trip-panel"><summary>Change pickup date</summary>
    <p>Same time, duration and price. Your current slot stays reserved until the change succeeds.</p>
    <input aria-label="New pickup date" type="date" min="${today}" max="${max.toISOString().slice(0,10)}" required>
    <button class="ride-btn" type="button" data-old="${escapeHtml(b.date)}" onclick="moveTrip(${Number(b.id)},this)">Save date</button></details>`;
}

async function moveTrip(id,button) {
  const input=button.previousElementSibling;
  if(!input.reportValidity()) return;
  const previousDate=button.dataset.old,date=input.value;
  if(date===previousDate) return showToast('Choose a different date','error');
  button.disabled=true;
  try {
    const res=await authFetch(BOOKING_API+'/'+id+'/reschedule',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({previousDate,date})});
    if(!res.ok) throw Error(res.status===409?'Slot unavailable or request changed. Refresh your bookings.':await errorMessage(res));
    document.getElementById('bookingLookupResult').hidden=true;
    showToast('Pickup date updated');
    await loadMyBookings();
  } catch(e) { showToast(e.message,'error'); }
  finally { button.disabled=false; }
}

const calendarPanel=document.getElementById('tripDates');
if(calendarPanel) calendarPanel.ontoggle=async()=>{
  if(!calendarPanel.open || !selectedBike) return;
  const bike=selectedBike, content=calendarPanel.lastElementChild;
  content.textContent='Checking availability…';
  try {
    const res=await authFetch(BOOKING_API+'/calendar/'+bike.id);
    if(!res.ok) throw Error();
    const days=await res.json();
    if(bike!==selectedBike) return;
    function draw(start) {
      const week=days.slice(start,start+7);
      content.replaceChildren();
      function button(label,disabled,action) {
        const btn=document.createElement('button');
        btn.type='button'; btn.textContent=label; btn.disabled=disabled; btn.onclick=action;
        content.append(btn);
      }
      button('‹ Previous',start===0,()=>draw(start-7));
      button('Next ›',start+7>=days.length,()=>draw(start+7));
      for(const day of week) {
        const label=new Date(day.date+'T12:00:00').toLocaleDateString('en-IN',{weekday:'short',day:'numeric',month:'short'});
        button(label+' · '+day.state,!['Open','Hours only'].includes(day.state),()=>{
          document.getElementById('pickupDate').value=day.date;
          calendarPanel.open=false;
          handlePickupDateChange();
        });
      }
    }
    draw(0);
  } catch { if(bike===selectedBike) content.textContent='Close and reopen to retry.'; }
};

function pickupHint(b, now=Date.now()) {
  const start=Date.parse(b.startDateTime+'+05:30');
  const end=Date.parse(b.endDateTime+'+05:30');
  const opens=start-30*60000;
  if(!Number.isFinite(start)||!Number.isFinite(end)) return {text:'Confirm the pickup schedule before handover.'};
  if(now>=end) return {blocked:true,text:'Pickup closed at '+shopStamp(b.endDateTime)};
  if(now>=start) return {text:'Pickup open until '+shopStamp(b.endDateTime)};
  const remaining=Math.ceil((opens-now)/60000);
  if(remaining<=0) return {early:true,text:'Early pickup available. Rent unchanged. Return by '+shopStamp(b.endDateTime)};
  const time=new Date(opens).toLocaleString('en-IN',{timeZone:'Asia/Kolkata',day:'numeric',month:'short',hour:'numeric',minute:'2-digit'});
  return {blocked:true,text:'Pickup opens '+time+' IST · '+Math.floor(remaining/60)+'h '+remaining%60+'m left'};
}

function handoverControls(b) {
  let action,label;
  if(b.status==='APPROVED' && b.paidAt && !b.returnedAt) {
    action=b.pickedUpAt?'return':'pickup';
    label=b.pickedUpAt?'Record return':pickupHint(b).early?'Early pickup':'Record pickup';
  } else if(b.returnedAt && b.depositRupees>0 && !b.depositRefundedAt) {
    action='refund'; label='Record deposit refund';
  }
  const hint=action==='pickup'?'<small style="display:block" data-window="'+Number(b.id)+'">'+pickupHint(b).text+'</small>':'';
  return tripHistory(b)+hint+(action?`<button type="button" class="table-btn success" onclick="manageTrip(${Number(b.id)},'${action}')">${label}</button>`:'');
}

if(document.getElementById('business')) setInterval(()=>{
  if(document.hidden) return;
  document.querySelectorAll('[data-window]').forEach(el=>{
    const b=bookingsCache.find(row=>Number(row.id)===Number(el.dataset.window));
    if(!b) return;
    const hint=pickupHint(b);
    el.textContent=hint.text;
    if(el.nextElementSibling?.matches('button')) el.nextElementSibling.textContent=hint.early?'Early pickup':'Record pickup';
  });
},15000);

function manageTrip(id,action) {
  const b=bookingsCache.find(row=>Number(row.id)===id);
  if(!b) return;
  const dialog=document.createElement('dialog');
  dialog.className='trip-panel';
  const lateHours=Math.max(0,Math.ceil((Date.now()-Date.parse(b.endDateTime+'+05:30'))/3600000))||0;
  const refund=action==='refund', returning=action==='return';
  dialog.innerHTML=`<form>
    <h3>Record ${action} · #${id}</h3>
    ${action==='pickup'?'<p data-clock></p>':''}
    <p>Record only cash already exchanged. No money moves online.</p>
    ${returning?`<p>Due ${shopStamp(b.endDateTime)} · ${lateHours} started hours late</p>`:''}
    ${returning && lateHours?`<label>Optional rate per hour (₹)<input type="number" min="0" step="1" name="rate"></label><output></output>`:''}
    ${refund?`<p>Confirm ₹${Number(b.depositRupees)} was returned in full.</p>`:`<label>${returning?'Late fee':'Refundable deposit'} collected (₹)<input type="number" name="amount" min="0" max="2147483647" step="1" required value="0"></label>`}
    <button type="button">Cancel</button><button type="submit">Confirm ${action}</button>
    <p role="alert"></p></form>`;
  document.body.append(dialog);

  const form=dialog.querySelector('form'), rate=form.elements.rate;
  const submit=form.querySelector('[type=submit]');
  let busy=false;
  function tick(){
    if(action!=='pickup') return;
    const hint=pickupHint(b);
    form.querySelector('[data-clock]').textContent=hint.text;
    submit.disabled=busy||!!hint.blocked;
    submit.textContent=hint.early?'Confirm early pickup':'Confirm pickup';
  }
  tick();
  const timer=action==='pickup'?setInterval(tick,1000):null;
  dialog.onclose=()=>{clearInterval(timer);dialog.remove()};
  if(rate) rate.oninput=()=>form.querySelector('output').textContent='Estimate ₹'+lateHours*Number(rate.value);
  form.querySelector('button').onclick=()=>dialog.close();
  form.onsubmit=async event=>{
    event.preventDefault();
    tick();
    if(submit.disabled) return;
    busy=true;
    submit.disabled=true;
    try {
      const options={method:'PUT'};
      if(!refund) Object.assign(options,{headers:{'Content-Type':'application/json'},body:JSON.stringify({amount:Number(form.elements.amount.value)})});
      const res=await adminFetch(BOOKING_API+'/manage/'+id+'/'+action,options);
      if(!res.ok) throw Error(await errorMessage(res));
      dialog.close();
      showToast('Record updated');
      await loadBookings();
    } catch(e) { form.querySelector('[role=alert]').textContent=e.message; busy=false; submit.disabled=false; tick(); }
  };
  dialog.showModal();
}
