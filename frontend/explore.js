const explore=(()=>{
  const el=id=>document.getElementById(id);
  const cap=el('dailyLimit'), available=el('availableOnly'), recent=el('recentRides');
  if(!cap)return {timeline};
  const params=new URLSearchParams(location.search);
  cap.value=params.get('budget')||'';
  if(!cap.checkValidity())cap.value='';
  available.checked=params.get('ready')==='1';
  const photos=el('photoView');
  let gallery=[], position=0;
  function historyIds(){
    try {
      const ids=JSON.parse(localStorage.getItem('ride.recent'));
      return Array.isArray(ids)?ids.filter(Number.isSafeInteger).slice(0,5):[];
    } catch{return []}
  }
  function remember(id){
    try{localStorage.setItem('ride.recent',JSON.stringify([id,...historyIds().filter(n=>n!==id)].slice(0,5)))}catch{}
  }
  function show(index){
    position=(index+gallery.length)%gallery.length;
    const b=gallery[position];
    remember(b.id);
    const img=el('ridePhoto');
    img.alt=b.name; img.src=imageSrc(b.imageUrl);
    img.classList.remove('magnified');
    el('photoZoom').textContent='Zoom in';
    el('photoLabel').textContent=b.name+' · '+(position+1)+' of '+gallery.length;
    el('photoDetails').href='vehicle.html?id='+Number(b.id);
    if(!photos.open) photos.showModal();
  }
  el('photoPrev').onclick=()=>show(position-1);
  el('photoNext').onclick=()=>show(position+1);
  el('photoZoom').onclick=e=>e.target.textContent=el('ridePhoto').classList.toggle('magnified')?'Zoom out':'Zoom in';
  photos.onkeydown=e=>{
    if(e.key==='ArrowRight')show(position+1);
    if(e.key==='ArrowLeft')show(position-1);
  };
  photos.onclose=()=>shelf(sortedVehicles(filteredVehicles()));
  document.addEventListener('click',e=>{
    const link=e.target.closest('a[href^="vehicle.html?id="]');
    if(link) remember(Number(new URL(link.href).searchParams.get('id')));
    const btn=e.target.closest('[data-photo]');
    if(!btn)return;
    gallery=sortedVehicles(filteredVehicles()).filter(b=>b.imageUrl);
    const index=gallery.findIndex(b=>b.id===Number(btn.dataset.photo));
    if(index>=0)show(index);
  });
  function shelf(list){
    const ids=historyIds();
    const viewed=ids.map(id=>bikes.find(b=>b.id===id)).filter(Boolean);
    recent.replaceChildren();
    recent.hidden=!viewed.length;
    if(!viewed.length)return;
    const group=(title,items)=>{
      if(!items.length)return;
      const heading=document.createElement('strong');
      heading.textContent=title;
      const row=document.createElement('div');
      row.append(heading);
      items.forEach(b=>{
        const a=document.createElement('a');
        a.href='vehicle.html?id='+Number(b.id);
        a.textContent=b.name+(b.pricePerDay>0?' · ₹'+Number(b.pricePerDay)+'/day':'');
        row.append(a);
      });
      recent.append(row);
    };
    group('Recently viewed',viewed);
    const ref=viewed[0];
    const picks=list.filter(b=>b.available&&!ids.includes(b.id)&&normalizedVehicleCategory(b)===normalizedVehicleCategory(ref))
      .sort((a,b)=>Math.abs(a.pricePerDay-ref.pricePerDay)-Math.abs(b.pricePerDay-ref.pricePerDay));
    group('Similar to '+ref.name,picks.slice(0,3));
    const clear=document.createElement('button');
    clear.type='button';clear.className='ride-btn';clear.textContent='Clear recent rides';
    clear.onclick=()=>{try{localStorage.removeItem('ride.recent')}catch{}recent.hidden=true;recent.replaceChildren()};
    recent.append(clear);
  }
  function reset(){
    cap.value='';available.checked=false;
    const url=new URL(location.href);
    url.searchParams.delete('budget');url.searchParams.delete('ready');
    history.replaceState({},'',url);
  }
  cap.oninput=available.onchange=()=>renderBikes();
  el('clearLimits').onclick=()=>{reset();renderBikes()};
  window.addEventListener('pageshow',e=>{if(e.persisted)renderBikes()});
  function timeline(b){
    if(['CANCELLED','REJECTED','EXPIRED'].includes(b.status))return '';
    const step=b.returnedAt||b.status==='COMPLETED'?3:b.pickedUpAt?2:b.status==='APPROVED'?1:0;
    return '<ol class="trip-track" aria-label="Booking progress">'+['Requested','Approved','Picked up','Returned'].map((label,i)=>
      '<li '+(i===step?'aria-current="step"':'')+' class="'+(i<=step?'reached':'')+'">'+label+'</li>').join('')+'</ol>';
  }
  return {shelf,reset,timeline,matches:b=>(!available.checked||b.available)&&(!cap.value||(b.pricePerDay>0&&b.pricePerDay<=Number(cap.value)))};
})();
