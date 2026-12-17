// Use paise for every addition. Rental and late-fee receipts belong to their
// collection month, regardless of the scheduled pickup or deposit.
function rentalReport(month, bookings, entries) {
  const paise=v=>Math.round(Number(v||0)*100);
  const months=Array.from({length:6},(_,i)=>{
    const date=new Date(month+'-01T00:00:00Z');
    date.setUTCMonth(date.getUTCMonth()-5+i);
    return {month:date.toISOString().slice(0,7),rent:0,fees:0,cost:0};
  });
  const find=date=>months.find(row=>date?.slice(0,7)===row.month);
  const ranks=new Map();
  for(const b of bookings) {
    const rent=find(b.paidAt), fee=find(b.returnedAt);
    if(rent) rent.rent+=paise(b.totalAmount);
    if(fee) fee.fees+=paise(b.lateFeeRupees);
    if(b.pickedUpAt?.startsWith(month)) {
      const id=b.bikeId??b.bikeName;
      if(!ranks.has(id)) ranks.set(id,{vehicle:'#'+id+' · '+b.bikeName,count:0});
      ranks.get(id).count++;
    }
  }
  for(const e of entries) {
    const row=find(e.day);
    if(row) row.cost+=paise(e.cost);
  }
  for(const row of months) {
    row.revenue=row.rent+row.fees;
    row.profit=row.revenue-row.cost;
  }
  return {months,top:[...ranks.values()].sort((a,b)=>b.count-a.count),
    current:entries.filter(e=>e.day.startsWith(month))};
}

function reportCsv(rows) {
  return '\uFEFF'+rows.map(row=>row.map(value=>{
    let s=String(value??'');
    if(typeof value==='string' && /^[\s\u0000-\u001f]*[=+@-]/.test(s)) s="'"+s;
    return '"'+s.replaceAll('"','""')+'"';
  }).join(',')).join('\r\n');
}

function reportPdf(rows,month) {
  const canvas=document.createElement('canvas');
  canvas.width=1190; canvas.height=1684;
  const ctx=canvas.getContext('2d');
  const pages=Math.ceil(rows.length/35);
  let pdf='%PDF-1.4\n';
  const offsets=[];
  function object(body) {
    offsets.push(pdf.length);
    pdf+=offsets.length+' 0 obj\n'+body+'\nendobj\n';
  }
  object('<< /Type /Catalog /Pages 2 0 R >>');
  object('<< /Type /Pages /Count '+pages+' /Kids ['+Array.from({length:pages},(_,i)=>(3+i*3)+' 0 R').join(' ')+'] >>');
  for(let i=0;i<pages;i++) {
    ctx.fillStyle='white';ctx.fillRect(0,0,1190,1684);
    ctx.fillStyle='#132039';ctx.fillRect(0,0,1190,150);
    ctx.fillStyle='white';ctx.font='bold 38px sans-serif';
    ctx.fillText('BikeRental   /   Monthly report   ·   '+month,54,92);
    rows.slice(i*35,i*35+35).forEach((row,j)=>{
      const title=row.length===1;
      ctx.fillStyle=title?'#ac4200':'#14253a';
      ctx.font=(title?'bold 25':'22')+'px sans-serif';
      ctx.fillText(row.join('    |    '),54,206+39*j,1080);
    });
    ctx.font='21px sans-serif';ctx.fillStyle='#485366';
    ctx.fillText('INR · Recorded receipts less logged expenses · Deposits excluded',54,1620);
    ctx.fillText((i+1)+' / '+pages,1030,1620);
    const data=atob(canvas.toDataURL('image/jpeg',0.92).split(',')[1]);
    const cmd='q 595 0 0 842 0 0 cm /I Do Q';
    object('<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /XObject << /I '+(4+i*3)+' 0 R >> >> /Contents '+(5+i*3)+' 0 R >>');
    object('<< /Type /XObject /Subtype /Image /Width 1190 /Height 1684 /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length '+data.length+' >>\nstream\n'+data+'\nendstream');
    object('<< /Length '+cmd.length+' >>\nstream\n'+cmd+'\nendstream');
  }
  const x=pdf.length,n=offsets.length+1;
  pdf+='xref\n0 '+n+'\n0000000000 65535 f \n'+offsets.map(v=>String(v).padStart(10,'0')+' 00000 n \n').join('')+
    'trailer\n<< /Size '+n+' /Root 1 0 R >>\nstartxref\n'+x+'\n%%EOF';
  return new Blob([Uint8Array.from(pdf,c=>c.charCodeAt(0))],{type:'application/pdf'});
}

function setupBusiness() {
  const el=id=>document.getElementById(id);
  const panel=el('business'), month=el('reportMonth'), body=el('reportBody'), status=el('reportStatus');
  const expense=el('expenseForm'), access=el('accessForm'), fields=expense.elements;
  const today=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Kolkata'}).format(new Date());
  const api=BOOKING_API+'/manage/dashboard';
  month.value=month.max=today.slice(0,7);
  fields.day.value=fields.day.max=today;
  const money=n=>'₹'+(n/100).toLocaleString('en-IN',{minimumFractionDigits:2,maximumFractionDigits:2});
  const actorTime=e=>e.loggedAt.slice(0,19).replace('T',' ');
  let version=0;
  async function request(url,options={}) {
    const response=await adminFetch(url,{cache:'no-store',...options});
    if(!response.ok) throw Error(await errorMessage(response));
    return response.json();
  }
  function table(id,headers,rows,bar=-1) {
    const target=el(id);
    target.className='ledger-scroll';
    if(!rows.length) {target.textContent='No records for this selection.';return}
    const table=document.createElement('table');
    const head=table.createTHead().insertRow();
    headers.forEach(label=>{
      const th=document.createElement('th');
      th.textContent=label;
      head.append(th);
    });
    const tbody=table.createTBody();
    const max=bar<0?1:rows.reduce((m,row)=>Math.max(m,row[bar]),1);
    for(const row of rows) {
      const tr=tbody.insertRow();
      row.forEach((v,i)=>{
        const cell=tr.insertCell();
        cell.textContent=v;
        if(i===bar) {
          const meter=document.createElement('meter');
          meter.max=max;meter.value=v;meter.setAttribute('aria-label',headers[i]);
          cell.append(meter);
        }
      });
    }
    target.replaceChildren(table);
  }
  function download(blob,ext) {
    const link=document.createElement('a');
    link.href=URL.createObjectURL(blob);
    link.download='BikeRental-report-'+month.value+'.'+ext;
    link.click();
    setTimeout(()=>URL.revokeObjectURL(link.href),30000);
  }
  function render(data,bookings,bikes,users) {
    const {months,top,current}=rentalReport(month.value,bookings,data.entries);
    const m=months.at(-1);
    const cards=[['Rent collected',m.rent],['Late fees',m.fees],['Revenue',m.revenue],['Expenses',m.cost],['Estimated profit',m.profit]];
    el('reportCards').replaceChildren(...cards.map(([label,value])=>{
      const div=document.createElement('div'),n=document.createElement('strong');
      n.textContent=money(value);div.append(label,n);return div;
    }));
    const columns=['Month','Rent','Late fees','Revenue','Expenses','Est. profit'];
    const trend=months.map(r=>[r.month,r.rent,r.fees,r.revenue,r.cost,r.profit]);
    table('reportTrend',columns,trend.map(([date,...values])=>[date,...values.map(money)]));
    const leaders=top.map(v=>[v.vehicle,v.count]);
    table('reportTop',['Vehicle','Pickups'],leaders,1);
    const vehicle=e=>e.vehicleId?'#'+e.vehicleId+' · '+e.vehicle:'Shop';
    const costs=current.filter(e=>e.cost!=null).map(e=>[e.day,e.category,vehicle(e),e.litres??'',e.cost,e.note]);
    const costHeader=['Date','Category','Vehicle','Litres','Cost (INR)','Note'];
    table('expenseList',costHeader,costs);
    const rows=[['Financial summary (INR)'],columns,...trend.map(([date,...values])=>[date,...values.map(v=>v/100)]),
      ['Recorded pickups · '+m.month],['Vehicle','Pickups'],...leaders,['Expenses · '+m.month],costHeader,...costs];
    el('reportCSV').onclick=()=>download(new Blob([reportCsv(rows)],{type:'text/csv;charset=utf-8'}),'csv');
    el('reportPDF').onclick=()=>download(reportPdf(rows,m.month),'pdf');
    const history=current.filter(e=>['SERVICE_START','SERVICE_END','MAINTENANCE'].includes(e.category));
    const selector=el('historyBike');
    selector.replaceChildren(new Option('All vehicles',''),...Array.from(new Map(history.map(e=>[e.vehicleId,vehicle(e)])),([id,label])=>new Option(label,id)));
    selector.onchange=()=>table('serviceHistory',['Date','Vehicle','Cost','Work'],
      history.filter(e=>!selector.value||Number(selector.value)===e.vehicleId).map(e=>[e.day,vehicle(e),e.cost==null?'—':money(Math.round(e.cost*100)),e.note]));
    selector.onchange();
    fields.vehicleId.replaceChildren(new Option('Choose vehicle',''),...bikes.map(b=>new Option('#'+b.id+' · '+b.name,b.id)));
    const blocked=new Map(data.blocked.map(e=>[e.customerId,e.note]));
    const customer=access.elements.customer;
    const title=u=>'#'+u.id+' · '+u.fullName;
    customer.replaceChildren(new Option('Select customer',''),...users.map(u=>new Option(title(u)+(blocked.has(u.id)?' · Blocked':''),u.id)));
    const button=access.querySelector('button');
    customer.onchange=()=>{
      button.disabled=!customer.value;
      button.textContent=blocked.has(Number(customer.value))?'Restore access':'Blacklist customer';
    };
    customer.onchange();
    table('blockedList',['Blocked customer','Reason'],users.filter(u=>blocked.has(u.id)).map(u=>[title(u),blocked.get(u.id)]));
    table('activityList',['Recorded (IST)','Actor','Action','Details'],current.map(e=>[actorTime(e),e.actor,e.category,
      [e.customerId?'Customer #'+e.customerId:'',e.vehicleId?vehicle(e):'',e.note].filter(Boolean).join(' · ')]));
    access.onsubmit=event=>{
      event.preventDefault();
      const blockedNow=blocked.has(Number(customer.value));
      if(!confirm(button.textContent+' for '+customer.selectedOptions[0].text+'?'))return;
      save(access,'/customers/'+customer.value,'PUT',{blocked:!blockedNow,reason:access.elements.reason.value.trim()});
    };
  }
  async function refresh() {
    const ticket=++version;
    body.hidden=true;
    if(!month.checkValidity()||!/^\d{4}-\d{2}$/.test(month.value)) {status.textContent='Choose a valid report month.';return}
    status.textContent='Loading reports…';
    try {
      const results=await Promise.all([api+'?month='+month.value,BOOKING_API,BIKE_API,ADMIN_USER_API].map(url=>request(url)));
      if(ticket!==version)return;
      render(...results);
      body.hidden=false;
      status.textContent='Showing '+month.value+' · Refresh after changes in other panels.';
    } catch(e) { if(ticket===version) status.textContent='Report unavailable. '+e.message; }
  }
  async function save(form,path,method,payload) {
    const button=form.querySelector('button');
    if(button.disabled)return;
    button.disabled=true;
    try {
      await request(api+path,{method,headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});
      if(payload.day)month.value=payload.day.slice(0,7);
      form.reset();
      fields.day.value=today;
      fields.category.onchange();
      showToast('Saved');
      await refresh();
    } catch(e) {showToast(e.message,'error')}
    finally {button.disabled=false;if(form===access)access.elements.customer.onchange()}
  }
  fields.category.onchange=()=>{
    const type=fields.category.value;
    fields.vehicleId.required=type!=='OTHER';
    fields.litres.disabled=fields.litres.parentElement.hidden=type!=='FUEL';
    fields.cost.min=type==='MAINTENANCE'?'0':'0.01';
  };
  fields.category.onchange();
  expense.onsubmit=event=>{
    event.preventDefault();
    const payload=Object.fromEntries(new FormData(expense));
    for(const name of ['vehicleId','cost','litres'])payload[name]=payload[name]?Number(payload[name]):null;
    if(confirm('Record '+payload.category+' · ₹'+payload.cost+' on '+payload.day+'? This entry will be permanent.'))
      save(expense,'/expenses','POST',payload);
  };
  month.onchange=refresh;
  el('reportRefresh').onclick=refresh;
  panel.ontoggle=()=>{if(panel.open)refresh()};
}
if(typeof document!=='undefined')setupBusiness();
