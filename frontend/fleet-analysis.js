const fleetAnalysis = (() => {
  const day = 86400000;
  const accepted = new Set(['APPROVED','COMPLETED']);
  const positive = new Set('good great best smooth excellent clean comfortable helpful amazing loved perfect reliable friendly easy fantastic nice awesome badhiya accha achha अच्छा बढ़िया'.split(' '));
  const negative = new Set('bad poor worst rude dirty broken uncomfortable expensive late terrible unsafe disappointing delayed kharab bura खराब बुरा'.split(' '));

  function tone(comment) {
    let plus=false, minus=false, negate=0;
    for (const word of String(comment || '').toLowerCase().match(/[\p{L}\p{M}']+/gu)||[]) {
      if (["no","never","not","isn't","wasn't","nahi","नहीं"].includes(word)) {
        negate=2;
        continue;
      }
      const score=positive.has(word)?1:negative.has(word)?-1:0;
      if (score) {
        if ((score>0) !== (negate>0)) plus=true;
        else minus=true;
        negate=0;
      } else if(negate) negate--;
    }
    return plus && minus?'mixed':plus?'positive':minus?'negative':'unclear';
  }

  // Four full seven-day windows, newest first. Today and future pickups are separate.
  function weeks(rows, today) {
    const counts=[0,0,0,0];
    const origin=Date.parse(today+'T00:00:00Z');
    for(const r of rows) {
      if(!accepted.has(r.status)) continue;
      const age=(origin-Date.parse(r.date+'T00:00:00Z'))/day;
      if(age>=1 && age<=28) counts[Math.floor((age-1)/7)]++;
    }
    return counts;
  }
  function estimate(counts) {
    const total=counts.reduce((a,b)=>a+b,0);
    if(total<6 || counts.filter(Boolean).length<3) return null;
    return Math.round(counts.reduce((sum,n,i)=>sum+n*(4-i),0)/10);
  }
  function price(bike,counts) {
    const current=Number(bike.pricePerDay);
    if(!bike.available || bike.maintenance || !(current>0) || !Number.isFinite(current) || estimate(counts)===null) return null;
    const recent=counts[0]+counts[1], older=counts[2]+counts[3];
    if(older<2) return null;
    const change=recent>=older*1.25?5:recent<=older*0.75?-5:0;
    return {recent,older,change,rate:Math.round(current*(100+change))/100};
  }
  function render(fleet,rows) {
    const root=document.getElementById('fleetAnalysis');
    if(!root) return;
    root.replaceChildren();
    const today=new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Kolkata'}).format(new Date());
    const counts=weeks(rows,today), next=estimate(counts);
    function add(tag,content) {
      const el=document.createElement(tag);
      el.textContent=content;
      root.append(el);
    }
    add('h3','Pickup forecast · next 7 days');
    add('p',next===null?'Not enough history for a forecast.': 'About '+next+' approved pickups across the fleet.');
    add('small','Weekly pickups, newest first · '+counts.join(' / ')+'. Based on approved and completed pickups over 28 full days in India. The last four weeks carry weights of 40%, 30%, 20% and 10%.');
    add('h3','Daily rate suggestions');
    add('small','For each vehicle, compare the latest 14 days with the previous 14. A change of at least 25% suggests a 5% rate adjustment. Rates stay unchanged unless you edit them.');
    const byBike=new Map();
    for(const r of rows) {
      if(r.bikeId==null) continue;
      const key=String(r.bikeId);
      if(!byBike.has(key)) byBike.set(key,[]);
      byBike.get(key).push(r);
    }
    let eligible=0;
    for(const bike of fleet) {
      const advice=price(bike,weeks(byBike.get(String(bike.id))||[],today));
      if(!advice) continue;
      const {older,recent,rate,change}=advice;
      eligible++;
      add('p',bike.name+' · '+older+' to '+recent+' pickups · '+(change===0?'Keep':change>0?'Consider +5% at':'Consider −5% at')+' ₹'+rate.toLocaleString('en-IN')+'/day');
    }
    if(!eligible) add('p','No eligible vehicles yet. Forecasts need 6 pickups across at least 3 weeks. Rates also need 2 pickups in the older fortnight and an active vehicle.');
    add('h3','Review sentiment · all pickup dates');
    const scores={positive:0,mixed:0,negative:0,unclear:0};
    const reviews=rows.filter(r=>r.rideRating && String(r.rideComment||'').trim());
    for(const r of reviews) scores[tone(r.rideComment)]++;
    add('p',reviews.length?Object.entries(scores).map(([k,v])=>v+' '+k).join(' · '):'No written reviews yet.');
    add('small','Word-based estimates for written reviews only. Slang, sarcasm and mixed languages can be misread. Check the original review before acting.');
  }
  return {tone,weeks,estimate,price,render};
})();
if(typeof module!=='undefined') module.exports=fleetAnalysis;
