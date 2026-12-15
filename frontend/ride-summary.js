// Use only fields supplied by the current vehicle record.
function rideSummary(bike) {
  const facts=[];
  const year=Number(bike.modelYear);
  const fuel=String(bike.fuelType||'').toUpperCase();
  if(Number.isInteger(year) && year>=1900 && year<=new Date().getFullYear()+1) facts.push(String(year));
  if(fuel==='ELECTRIC' || fuel==='PETROL') facts.push(fuel.toLowerCase());
  facts.push(/scoot/i.test(bike.type)?'scooter':/bike|motorcycle|bullet/i.test(bike.type)?'motorcycle':'vehicle');
  const valid=x=>Number.isFinite(Number(x)) && Number(x)>0;
  if(fuel==='ELECTRIC' && valid(bike.claimedRangeKm)) facts.push('with a claimed range of '+Number(bike.claimedRangeKm)+' km');
  if(fuel==='PETROL' && valid(bike.displacementCc)) facts.push('with a '+Number(bike.displacementCc)+' cc engine');
  const terms=[];
  if(valid(bike.pricePerHour)) terms.push('hourly');
  if(valid(bike.pricePerDay)) terms.push('daily');
  let text='This '+facts.join(' ');
  if(!bike.available || bike.maintenance) return text+' is currently unavailable.';
  return text+(terms.length?' offers '+terms.join(' and ')+' rentals. Check your pickup time before booking.':' has no listed rate yet.');
}
if(typeof module!=='undefined') module.exports=rideSummary;
