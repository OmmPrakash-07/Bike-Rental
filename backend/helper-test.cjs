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
