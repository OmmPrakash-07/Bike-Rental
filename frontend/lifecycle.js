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
  return tripHistory(b)+tripOptions(b,true)+hint+(action?`<button type="button" class="table-btn success" onclick="manageTrip(${Number(b.id)},'${action}')">${label}</button>`:'');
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
    ${action==='pickup' && b.agreementAt?`<label>Pickup code<input name="passcode" required autocomplete="off" maxlength="32"></label>
       <label hidden data-reader>Read QR from photo<input type="file" accept="image/*" capture="environment"></label>
       <label><input type="checkbox" required name="licence"> I checked the rider’s original licence, validity and vehicle class in person</label>`:''}
    <button type="button">Cancel</button><button type="submit">Confirm ${action}</button>
    <p role="alert"></p></form>`;
  document.body.append(dialog);

  const form=dialog.querySelector('form'), rate=form.elements.rate;
  const reader=form.querySelector('[data-reader]');
  if(reader && window.BarcodeDetector){
    reader.hidden=false;
    reader.querySelector('input').onchange=async e=>{
      const msg=form.querySelector('[role=alert]');
      form.elements.passcode.value='';
      let img;
      try{
        img=await createImageBitmap(e.target.files[0]);
        const [qr]=await new BarcodeDetector({formats:['qr_code']}).detect(img);
        if(!/^[A-F0-9]{24}$/.test(qr?.rawValue))throw Error();
        form.elements.passcode.value=qr.rawValue;
        msg.textContent='Code read. Confirm the licence before pickup.';
      }catch{msg.textContent='Cannot read this QR. Type the code shown below it.'}
      finally{img?.close();e.target.value=''}
    };
  }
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
      if(!refund) Object.assign(options,{headers:{'Content-Type':'application/json'},body:JSON.stringify({amount:Number(form.elements.amount.value),code:form.elements.passcode?.value.replace(/[ -]/g,'').toUpperCase(),checked:form.elements.licence?.checked})});
      const res=await adminFetch(BOOKING_API+'/manage/'+id+'/'+action,options);
      if(!res.ok) throw Error(await errorMessage(res));
      dialog.close();
      showToast('Record updated');
      await loadBookings();
    } catch(e) { form.querySelector('[role=alert]').textContent=e.message; busy=false; submit.disabled=false; tick(); }
  };
  dialog.showModal();
}


function tripOptions(b,admin){
  const id=Number(b.id);
  let html=b.cancellationReason?'<p>Cancellation reason · '+escapeHtml(b.cancellationReason)+'</p>':'';
  const button=(label,fn)=>'<button type="button" class="'+(admin?'table-btn success':'btn-secondary')+'" onclick="'+fn+'">'+label+'</button> ';
  if(b.agreementAt) html+='<p>Agreement v1 · '+shopStamp(b.agreementAt)+(b.licenceCheckedAt?' · Licence checked in person':'')+'</p>';
  if(!admin && b.status==='APPROVED' && !b.pickedUpAt && Date.parse(b.endDateTime+'+05:30')>Date.now())
    html+=button(b.agreementAt?'New pickup QR':'Get pickup pass','pickupPass('+id+')');
  if(admin && b.agreementAt && b.pickedUpAt && !b.returnedAt)
    html+=button('Emergency contact','viewEmergency('+id+')');
  if(b.extensionStatus){
    html+='<p>Extension · +'+Number(b.extensionHours)+' h · '+escapeHtml(b.extensionStatus)+
      (b.extensionStatus==='APPROVED'?' · Agreed extra rent ₹'+Number(b.extensionQuote)+' (separate from invoice)':'')+'</p>';
    if(admin && b.extensionStatus==='PENDING')html+=button('Review extension','rideExtension('+id+',true)');
  }
  if(b.pickedUpAt && !b.returnedAt){
    html+='<p>Return by '+shopStamp(b.endDateTime)+'</p>';
    if(!admin && b.paidAt && !b.extensionStatus && b.status==='APPROVED' && Date.parse(b.endDateTime+'+05:30')>Date.now())
      html+=button('Request extension','rideExtension('+id+',false)');
  }
  if(admin && ['APPROVED','COMPLETED'].includes(b.status)){
    html+=button('Pickup checklist','inspectRide('+id+',false)');
    if(b.pickedUpAt)html+=button('Return checklist','inspectRide('+id+',true)');
  }
  return html;
}

function rideForm(title,fields,save){
  const d=document.createElement('dialog');
  d.className='trip-panel';
  d.setAttribute('aria-label',title);
  d.innerHTML='<form><h3></h3>'+fields+'<button type="button" data-close>Close</button><p role="alert"></p></form>';
  d.querySelector('h3').textContent=title;
  const form=d.querySelector('form');
  form.querySelector('[data-close]').onclick=()=>d.close();
  d.onclose=()=>d.remove();
  form.onsubmit=async e=>{
    e.preventDefault();
    if(!save || form.ariaBusy==='true')return;
    form.ariaBusy='true';
    const msg=form.querySelector('[role=alert]');
    msg.textContent='Saving…';
    try{
      const response=await save(form.elements,e.submitter);
      if(!response.ok){
        if(form.elements.notes && response.status===409)
          throw Error('Checklist already saved or handover stage closed. Refresh bookings and reopen the checklist.');
        if(form.elements.notes && [400,413].includes(response.status))
          throw Error('Confirm all checks and try a smaller photo. Notes must be 240 characters or fewer.');
        if(response.status===409){
          const detail=await errorMessage(response);
          throw Error(detail && detail!=='Conflict'?detail:'Ride status changed. Refresh the booking before retrying.');
        }
        throw Error(await errorMessage(response));
      }
      d.close();
      showToast('Saved');
      await (typeof loadBookings==='function'?loadBookings():loadMyBookings());
    }catch(error){msg.textContent=error.message;}
    finally{form.ariaBusy='false';}
  };
  document.body.append(d);
  d.showModal();
  return form;
}

function ridePut(fetcher,path,data){
  return fetcher(BOOKING_API+path,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)});
}

function rideExtension(id,admin){
  const fields=admin?
    '<label>Agreed extra rent (₹)<input type="number" name="quote" required min="0" max="2147483647" step="1"></label><button type="submit" value="yes">Approve</button><button value="no" formnovalidate>Decline</button>':
    '<p>One request per ride. Your return time stays the same until approval.</p><label>Extra hours (1–24)<input type="number" name="hours" min="1" max="24" required step="1"></label><button type="submit">Send request</button>';
  rideForm('Extension · #'+id,'<p>Agree on extra rent with the shop. No automatic charges.</p>'+fields,(f,btn)=>
    admin?ridePut(adminFetch,'/manage/'+id+'/extension',btn.value==='yes'?{approve:true,quote:f.quote.valueAsNumber}:{approve:false}):
      ridePut(authFetch,'/'+id+'/extend',{hours:f.hours.valueAsNumber}));
}

async function privateJpeg(file){
  if(!file)return null;
  if(file.size>10485760 || !['image/jpeg','image/png','image/webp'].includes(file.type))throw Error('Choose a JPEG, PNG or WebP up to 10 MB.');
  const bitmap=await createImageBitmap(file);
  try{
    const canvas=document.createElement('canvas'), scale=Math.min(1,1200/Math.max(bitmap.width,bitmap.height));
    canvas.width=Math.max(1,Math.round(bitmap.width*scale));
    canvas.height=Math.max(1,Math.round(bitmap.height*scale));
    canvas.getContext('2d').drawImage(bitmap,0,0,canvas.width,canvas.height);
    const photo=canvas.toDataURL('image/jpeg',0.72).split(',')[1];
    if(!photo || photo.length>1000000)throw Error('Choose a smaller image.');
    return photo;
  }finally{bitmap.close();}
}

async function inspectRide(id,returning){
  const stage=returning?'return':'pickup',path='/manage/'+id+'/inspection/'+stage;
  try{
    const res=await adminFetch(BOOKING_API+path,{cache:'no-store'});
    if(!res.ok)throw Error(await errorMessage(res));
    const report=res.status===204?null:await res.json();
    const b=bookingsCache.find(item=>Number(item.id)===id);
    if(!report && (b?.status!=='APPROVED'||b.returnedAt||Boolean(b.pickedUpAt)!==returning)){
      showToast('No checklist recorded for this stage.');return;
    }
    const form=rideForm((returning?'Return':'Pickup')+' checklist · #'+id,
      '<p>Admin only · '+(report?'Saved record':'Save once before confirming '+stage)+ '</p><fieldset>'+
      ['Keys checked','Fuel checked','Condition checked'].map(label=>'<label><input type="checkbox" required> '+label+'</label>').join('')+
      '<label>Notes (optional)<textarea name="notes" maxlength="240"></textarea></label></fieldset>'+
      (report?'':'<label>Damage photo (optional)<input type="file" name="photo" accept="image/jpeg,image/png,image/webp"></label><button type="submit">Save checklist</button>'),
      report?null:async f=>ridePut(adminFetch,path,{keysChecked:true,fuelChecked:true,conditionChecked:true,notes:f.notes.value,photo:await privateJpeg(f.photo.files[0])}));
    if(!report){
      const input=form.elements.photo;
      const preview=new Image();
      preview.alt='Selected damage photo · '+stage;
      const submit=form.querySelector('[type=submit]');
      const message=form.querySelector('[role=alert]');
      input.onchange=async()=>{
        const file=input.files[0];
        preview.remove();
        message.textContent='';
        submit.disabled=!!file;
        input.setCustomValidity('');
        if(!file)return;
        try{
          const jpeg=await privateJpeg(file);
          if(input.files[0]!==file)return;
          preview.src='data:image/jpeg;base64,'+jpeg;
          submit.before(preview);
          submit.disabled=false;
        }catch(error){
          if(input.files[0]!==file)return;
          message.textContent=error.name==='InvalidStateError'?'Cannot read this photo. Choose another image.':error.message;
          input.setCustomValidity(message.textContent);
        }
      };
      const clear=document.createElement('button');
      clear.type='button';
      clear.textContent='Remove photo';
      clear.onclick=()=>{input.value='';input.onchange()};
      submit.before(clear);
    }
    if(report){
      form.querySelector('fieldset').disabled=true;
      form.querySelectorAll('input').forEach(c=>c.checked=true);
      form.elements.notes.value=report.notes||'';
      if(report.photo){
        const img=new Image();
        img.alt='Damage at '+stage;
        img.src='data:image/jpeg;base64,'+report.photo;
        form.append(img);
      }
    }
  }catch(error){showToast(error.message);}
}

async function viewEmergency(id){
  try{
    const r=await adminFetch(BOOKING_API+'/manage/'+id+'/emergency',{cache:'no-store'});
    if(!r.ok)throw Error();
    alert((await r.json()).phone || 'No emergency contact available.');
  }catch{showToast('Could not load contact.')}
}

async function pickupPass(id){
  const d=document.createElement('dialog');
  d.className='trip-panel';
  d.setAttribute('aria-label','Pickup pass');
  d.innerHTML='<p role="status">Loading booking…</p><button type="button">Close</button>';
  document.body.append(d);
  let timer;
  d.onclose=()=>{clearTimeout(timer);d.remove()};
  d.querySelector('button').onclick=()=>d.close();
  d.showModal();
  try{
    const res=await authFetch(BOOKING_API+'/'+id,{cache:'no-store'});
    if(!res.ok)throw Error();
    const b=await res.json();
    if(!d.open)return;
    const f=document.createElement('form');
    f.innerHTML=`<h3>Pickup pass · #${Number(id)}</h3>
      <p></p>
      <p>Rental agreement v1 · Pay the agreed rent at pickup, show your original valid driving licence and return the vehicle by the due time unless an extension is approved.</p>
      ${b.agreementAt?'<p>Accepted '+shopStamp(b.agreementAt)+'</p>':`
        <label>Emergency mobile (optional)<input type="tel" name="phone" pattern="[6-9][0-9]{9}" placeholder="10 digits, India"></label>
        <p>Only with their permission. Staff can view it during the ride. It is cleared on return.</p>
        <label><input type="checkbox" required> I agree to these rental terms.</label>`}
      <p>Once enabled, a pass is required for pickup. Each new code replaces the previous one.</p>
      <button class="btn-primary">Generate 10-minute pass</button>`;
    f.querySelector('p').textContent=b.bikeName+' · ₹'+b.totalAmount+' · '+shopStamp(b.startDateTime)+' – '+shopStamp(b.endDateTime);
    const msg=d.querySelector('p');
    msg.textContent='';
    d.prepend(f);
    f.onsubmit=async e=>{
      e.preventDefault();
      const started=Date.now();
      f.querySelector('button').disabled=true;
      try{
        const r=await ridePut(authFetch,'/'+id+'/pass',{agreement:'v1',phone:f.elements.phone?.value||null});
        if(!r.ok)throw Error();
        const {code}=await r.json();
        if(!d.open)return;
        f.remove();
        msg.textContent='Show only to pickup staff. Valid up to 10 minutes or until pickup.';
        const manual=document.createElement('p');
        manual.textContent=code.match(/.{4}/g).join(' ');
        d.insertBefore(manual,msg);
        timer=setTimeout(()=>d.close(),Math.max(0,600000-Date.now()+started));
        d.addEventListener('close',()=>loadMyBookings(),{once:true});
        if(typeof qrcode==='function'){
          const qr=qrcode(0,'M');
          qr.addData(code);
          qr.make();
          const img=new Image();
          img.alt='Pickup QR. Code below.';
          img.src=qr.createDataURL(6,24);
          d.prepend(img);
        }
      }catch{msg.textContent='Could not display pass. Refresh My Bookings and try again.';f.querySelector('button').disabled=false}
    };
  }catch{d.querySelector('p').textContent='Refresh My Bookings and try again.'}
}
