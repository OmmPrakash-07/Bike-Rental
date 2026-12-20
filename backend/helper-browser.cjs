const {chromium}=require('playwright-core');
const path=require('node:path'),assert=require('node:assert/strict');
(async()=>{
 const browser=await chromium.launch({channel:'chrome',headless:true});
 try{
 for(const width of [375,1366]){
  const page=await browser.newPage({viewport:{width,height:820}});
  page.setDefaultTimeout(6000);
  const errors=[];
  page.on('pageerror',e=>errors.push(e.message));
  await page.route('**/*',route=>{
   const url=new URL(route.request().url());
   if(url.pathname==='/api/bikes/2')return route.fulfill({json:{id:2,name:'City Two',type:'Scooty',fuelType:'ELECTRIC',pricePerHour:50,pricePerDay:400,available:true}});
   if(url.pathname==='/api/bikes')return route.fulfill({json:[
     {id:1,name:'Road One',available:true,type:'Bike',fuelType:'PETROL',pricePerHour:100,pricePerDay:600},
     {id:2,name:'City Two',available:true,type:'Scooty',fuelType:'ELECTRIC',pricePerHour:50,pricePerDay:400}]});
   if(url.pathname.startsWith('/api/'))return route.fulfill({json:[]});
   if(url.origin!=='http://localhost')return route.abort();
   if(url.pathname==='/config.js')return route.fulfill({contentType:'application/javascript',body:'window.BIKE_RENTAL_CONFIG={API_BASE_URL:location.origin};'});
   return route.fulfill({path:path.resolve('../frontend','.'+url.pathname)});
  });
  await page.goto('http://localhost/vehicles.html');
  await page.click('#rideHelper > summary');
  await page.fill('#rideIntent input[name=query]','electric scooter under ₹850 for 2 days');
  await page.click('#rideIntent button');
  await page.waitForSelector('#intentResults a');
  assert.match(await page.innerText('#intentResults'),/City Two · ₹800/);
  await page.fill('#ridePlan [name=budget]','500');
  await page.click('#ridePlan button');
  await page.waitForSelector('#rideMatches a');
  assert.equal(await page.locator('#rideMatches a').count(),1);
  assert.equal(await page.getAttribute('#rideMatches a','href'),'vehicle.html?id=2');
  await page.selectOption('#ridePlan [name=unit]','hour');
  await page.fill('#ridePlan [name=duration]','2');
  await page.selectOption('#ridePlan [name=pickup]','21');
  await page.click('#ridePlan button');
  assert.match(await page.innerText('#rideMatches'),/12 billable hours/);
  assert.match(await page.innerText('#rideMatches'),/₹600/);
  await page.click('.ride-help summary');
  await page.fill('#rideQuestion input','cancel booking');
  await page.click('#rideQuestion button');
  assert.match(await page.innerText('#rideAnswer'),/pending/);
  assert.ok(await page.locator('#rideHelper').evaluate(el=>el.scrollWidth<=el.clientWidth+1));
  await page.goto('http://localhost/vehicle.html?id=2');
  await page.waitForSelector('#vehicleDetailContent:not([hidden])');
  assert.match(await page.innerText('#vehicleDetailSubtitle'),/electric scooter/);
  await page.goto('http://localhost/my-bookings.html');
  await page.evaluate(()=>{
    window.authFetch=async()=>new Response(JSON.stringify({id:2,bikeName:'City Two',totalAmount:400}));
    window.ridePut=async()=>new Response(JSON.stringify({code:'ABCD1234ABCD1234ABCD1234'}));
    pickupPass(2);
  });
  await page.check('dialog[open] input[type=checkbox]');
  await page.click('dialog[open] .btn-primary');
  await page.waitForSelector('dialog[open] img');
  assert.match(await page.innerText('dialog[open]'),/ABCD 1234/);
  assert.deepEqual(errors,[]);
  console.log('Ride finder passed at',width);
  await page.close();
 }
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
