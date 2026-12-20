const assert=require('node:assert/strict');
const {match,reply}=require('../frontend/ride-helper.js');
const fleet=[150,50,100,20,80].map((rate,id)=>({id:id+1,available:true,pricePerHour:rate,pricePerDay:rate*5}));
const all=[...fleet,{id:8,available:false,pricePerHour:1},{id:9,available:true,pricePerHour:1,maintenance:true},{id:10,available:true,pricePerHour:null}];
assert.deepEqual(match(all,500,'hour',2,20).results.map(x=>x.total),[40,100,160]);
assert.equal(match(all,500,'hour',2,21).count,12);
assert.equal(match(all,500,'hour',12,11).count,21);
assert.equal(match(all,239,'hour',2,21).results.length,0);
assert.equal(match(all,240,'hour',2,21).results.length,1);
assert.equal(match(fleet,300,'day',3).results[0].total,300);
assert.equal(match([],300,'day',1).results.length,0);
assert.equal(match(all,50,'hour',13,8),null);
assert.equal(match(all,50,'day',31),null);
for(const [q,response] of [
 ['cancel booking','Cancel'],['booking status','status'],['how do i pay','pickup'],['download receipt','PDF'],
 ['bike kaise book kare','Choose'],['otp code','inbox'],['raat','10 PM'],['coupon','expiry'],['xyz','one topic']
]) assert.ok(reply(q).includes(response),q);
console.log('Pricing, filters and help intents passed');
const {tone,weeks,estimate,price}=require('../frontend/fleet-analysis.js');
const describe=require('../frontend/ride-summary.js');
const sample=['2026-12-16','2026-12-15','2026-12-09','2026-12-08','2026-11-18','2026-11-17'].map(date=>({date,status:'APPROVED'}));
sample.push({date:'2026-12-14',status:'CANCELLED'});
assert.deepEqual(weeks(sample,'2026-12-16'),[2,1,0,1]);
assert.equal(estimate([1,1,1,1]),null);
assert.equal(estimate([4,3,2,1]),3);
assert.equal(price(fleet[0],[4,3,2,1]).rate,787.5);
assert.equal(price(fleet[0],[1,2,3,4]).rate,712.5);
assert.equal(price(fleet[0],[2,2,2,2]).rate,750);
assert.equal(price({...fleet[0],maintenance:true},[4,3,2,1]),null);
assert.equal(fleet[0].pricePerDay,750);
assert.equal(tone('Not good'),'negative');
assert.equal(tone('smooth ride but dirty seat'),'mixed');
assert.equal(tone('badhiya ride'),'positive');
assert.equal(tone('ok'),'unclear');
assert.match(describe({...fleet[0],type:'scooty',fuelType:'Electric',claimedRangeKm:90}),/claimed range of 90 km/);
assert.doesNotMatch(describe({available:true}),/null|undefined|km|cc engine/);
console.log('Forecast, price guidance, sentiment and descriptions passed');

const findRide=require('../frontend/ride-helper.js').search;
assert.equal(findRide(fleet,'bike under ₹500 for 2 hours',[1]).results[0].bike.id,1);
assert.equal(findRide(fleet,'bike under ₹100 for 3 days').results.length,0);
