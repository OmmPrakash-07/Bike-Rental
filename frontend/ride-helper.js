const rideHelper = (() => {
  const topics = [
    ["cancel cancellation cancel booking cancel ride pending hatao cancel kaise karu रद्द",
      "Open My Bookings and choose Cancel on your pending request. Only pending requests can be cancelled online."],
    ["payment pay payments paid cash online card upi paise paisa bhugtan भुगतान",
      "Pay at pickup. The shop records payment when you collect the vehicle. There is no online checkout."],
    ["pdf receipt invoice bill download rasid रसीद",
      "Open My Bookings to download a PDF summary. It becomes a receipt after the shop records payment."],
    ["coupon coupons discount promo offer code discount chhoot छूट",
      "Apply one coupon in the booking form. The server checks the code and expiry and calculates the final discount."],
    ["otp verification verify email inbox resend signup otp login password reset forgot पासवर्ड",
      "Check your inbox and spam folder. Use Resend after the countdown or Forgot password on the customer tab. Never share your code."],
    ["overnight late night closing charges overnight return timing raat रात",
      "Hourly rides ending after 10 PM have a 12-hour minimum and run until at least 8 AM the next day. Check your return time before submitting."],
    ["status pending approval approve approved track booking history bookings meri स्थिति",
      "Sign in and open My Bookings to see your status. A pending request holds the slot while the shop reviews it."],
    ["book reserve booking process rent rental duration hours days availability available kaise kare बुक",
      "Choose a vehicle, sign in and select a pickup date and duration. Check the available slot and amount before sending your request."]
  ];
  const words = text => text.toLowerCase().match(/[\p{L}\p{M}]+/gu) || [];
  // Small multinomial naïve Bayes intent model with add-one smoothing.
  // Only the built-in examples train the model. Questions stay in the browser.
  const vocabulary = new Set();
  const model = topics.map(([sample, answer]) => {
    const tokens = words(sample);
    const counts = new Map();
    for (const token of tokens) {
      vocabulary.add(token);
      counts.set(token, (counts.get(token) || 0) + 1);
    }
    return { counts, size:tokens.length, answer };
  });
  function reply(question) {
    const tokens = words(question).filter(w => vocabulary.has(w));
    const fallback = "I can help with booking status, cancellation, payment, receipts, coupons, OTPs and overnight charges. Try one topic at a time.";
    if (!tokens.length) return fallback;
    const ranked = model.map(m => ({
      answer:m.answer,
      score:tokens.reduce((sum,w)=>sum + Math.log((1+(m.counts.get(w)||0))/(m.size+vocabulary.size)),0)
    })).sort((a,b)=>b.score-a.score);
    return ranked[0].score-ranked[1].score < 0.1 ? fallback : ranked[0].answer;
  }

  function match(fleet, budget, unit, duration, pickup, preferred=[]) {
    const hourly = unit === "hour";
    if (!["hour","day"].includes(unit) || !Number.isSafeInteger(budget) || budget<1 ||
        !Number.isInteger(duration) || duration<1 || duration>(hourly?12:30) ||
        (hourly && (!Number.isInteger(pickup) || pickup<8 || pickup>22))) return null;
    // The return must reach both the next opening (hour 32) and the 12-hour minimum.
    const overnight = hourly && pickup+duration>22;
    const count = overnight ? Math.max(duration,12,32-pickup) : duration;
    const prices = fleet.filter(b=>b.available===true && !b.maintenance && b.id!=null)
      .map(b=>({bike:b,rate:Number(hourly?b.pricePerHour:b.pricePerDay)}))
      .filter(r=>Number.isFinite(r.rate) && r.rate>0)
      .map(r=>({...r,total:Math.round(r.rate*count*100)/100}))
      .sort((a,b)=>a.total-b.total);
    return {count,overnight,minimum:prices[0]?.total,results:prices.filter(r=>r.total<=budget).sort((a,b)=>Number(preferred.includes(b.bike.id))-Number(preferred.includes(a.bike.id))).slice(0,3)};
  }

  function search(fleet,text,saved=[]){
    const q=text.toLowerCase().replace(/,/g,'');
    const time=q.match(/\b(\d+)\s*(hour|hr|day|ghant|din)/);
    const unit=time && /hour|hr|ghant/.test(time[2])?'hour':'day';
    const limit=q.match(/(?:under|below|within|budget|up to|₹|rs\.?)\s*(?:₹|rs\.?)?\s*(\d+)/);
    const electric=/electric|\bev\b/.test(q), petrol=/petrol/.test(q);
    const scooter=/scoot/.test(q), bike=/bike|motorcycle/.test(q);
    const pool=fleet.filter(b=>(electric===petrol || String(b.fuelType).toLowerCase()===(electric?'electric':'petrol')) &&
      (bike===scooter || scooter===/scoot/i.test(b.type)));
    const result=match(pool,limit?Number(limit[1]):Number.MAX_SAFE_INTEGER,unit,time?Number(time[1]):1,8,saved);
    return result && {...result,unit,limit:limit?.[1]};
  }
  if (typeof document === 'undefined') return {match,reply,search};
  const byId = id=>document.getElementById(id);
  const form=byId('ridePlan'), out=byId('rideMatches'), question=byId('rideQuestion');
  const {unit,duration,pickup,budget}=form.elements;
  const money = n=>'₹'+n.toLocaleString('en-IN',{maximumFractionDigits:2});
  let current=false, submitted=false;
  function message(value) {
    const p=document.createElement('p');
    p.textContent=value;
    out.append(p);
  }
  function refresh() {
    if(results.childElementCount)suggest();
    out.replaceChildren();
    if (!submitted) return;
    if (!current) return message('Waiting for the fleet. Refresh the vehicle list if it fails to load.');
    const result=match(filteredVehicles(),Number(budget.value),unit.value,Number(duration.value),Number(pickup.value));
    if (!result) return message('Check the budget and rental duration.');
    if (result.overnight) message('Overnight rate applies. Your estimate covers '+result.count+' billable hours.');
    if (!result.results.length) return message(result.minimum==null
      ? 'No eligible rides for this rental type. Try clearing filters or changing the duration unit.'
      : 'No match within budget. The lowest estimate with these filters is '+money(result.minimum)+'.');
    for (const {bike,rate,total} of result.results) {
      const link=document.createElement('a'), amount=document.createElement('strong');
      link.href='vehicle.html?id='+encodeURIComponent(bike.id);
      link.textContent=bike.name+' · '+money(rate)+' × '+result.count+(unit.value==='day'?' day':' hour')+(result.count===1?'':'s');
      amount.textContent=money(total)+' →';
      link.append(amount);
      out.append(link);
    }
    message('Estimated before coupons. Open a ride to check your date and slot before booking.');
  }
  for(let h=8;h<=22;h++) pickup.add(new Option(String(h).padStart(2,'0')+':00',h));
  function updateUnit(){
    byId('planTime').hidden=unit.value!=='hour';
    duration.max=unit.value==='hour'?'12':'30';
  }
  updateUnit();
  unit.addEventListener('change',updateUnit);
  form.oninput=()=>{submitted=false;out.replaceChildren()};
  form.onsubmit=e=>{e.preventDefault();submitted=true;refresh()};
  const intent=byId('rideIntent'), results=byId('intentResults');
  function suggest(){
    let saved=[];
    if(intent.elements.saved.checked){
      try{saved=JSON.parse(localStorage.getItem('ride.saved')||'[]').map(Number)}catch{saved=[]}
    }
    const found=search(filteredVehicles(),intent.elements.query.value,saved);
    if(!current || !found || !found.results.length){
      results.textContent=!current?'Waiting for fleet data.':'No matches. Check your filters, budget and duration.';
      return;
    }
    results.textContent='Estimate for '+found.count+' '+found.unit+'(s) from 8 AM · '+(found.limit?'up to ₹'+found.limit:'any budget')+'. Check your actual slot before booking.';
    for(const {bike,total} of found.results){
      const a=document.createElement('a');
      a.href='vehicle.html?id='+encodeURIComponent(bike.id);
      a.style.color='var(--accent)';
      a.textContent=bike.name+' · '+money(total)+(saved.includes(Number(bike.id))?' · Saved':'');
      results.append(document.createElement('br'),a);
    }
  }
  intent.onsubmit=e=>{e.preventDefault();suggest()};
  intent.oninput=()=>results.replaceChildren();
  question.onsubmit=async e=>{
    e.preventDefault();
    const q=question.elements.question.value, output=byId('rideAnswer');
    if(!byId('useGemini').checked){output.textContent=reply(q);return}
    const btn=question.querySelector('button');
    btn.disabled=true;
    output.textContent='Checking…';
    try{
      const r=await authFetch(BOOKING_API+'/assistant',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({question:q})});
      const answer=r.ok && (await r.json()).answer;
      output.textContent=answer?'Gemini · '+answer:'Gemini unavailable. Local help · '+reply(q);
    }catch{output.textContent='Offline help · '+reply(q)}
    finally{btn.disabled=false}
  };
  return {refresh,ready(ok){current=ok;refresh()}};
})();
if(typeof module!=='undefined') module.exports=rideHelper;
