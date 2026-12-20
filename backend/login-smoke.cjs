// Run from RentalFlowTest against its random local port and disposable H2 database.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const path = require('node:path');
const root = path.resolve('../frontend');
const origin = 'http://localhost:' + Number(process.argv[2]);

async function exercise(browser, width, admin) {
  const context = await browser.newContext({serviceWorkers:"block",viewport:{width,height:820}});
  try {
    const page = await context.newPage();
    page.setDefaultTimeout(10000);
    // Serve repository assets on the test origin. Never contact production.
    await context.route('**/*', route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin) return route.abort();
      if (url.pathname.startsWith('/api/')) return route.continue();
      if (url.pathname === '/config.js') return route.fulfill({
        contentType:'application/javascript',body:'window.BIKE_RENTAL_CONFIG={API_BASE_URL:location.origin};'
      });
      const file = path.resolve(root,'.'+url.pathname);
      if (!file.startsWith(root+path.sep) || !require('node:fs').existsSync(file)) return route.abort();
      return route.fulfill({path:file});
    });
    await page.goto(origin+(admin?'/login.html':'/account.html'),{waitUntil:'domcontentloaded'});
    const login = admin?'/api/auth/login':'/api/user-auth/login';
    const password = admin?'#password':'#loginPassword';
    const button = admin?'#loginButton':'#userLoginButton';
    const response = endpoint => page.waitForResponse(r=>new URL(r.url()).pathname===endpoint);
    await page.fill(admin?'#username':'#loginEmail',admin?'fixture':'rider@example.com');
    await page.fill(password,'Incorrect123');
    const denied = response(login);
    await page.click(button);
    assert.equal((await denied).status(),401);
    await page.waitForSelector(admin?'#loginError':'#authError');
    await page.fill(password,admin?'fixture-only':'Fixture12345');
    const success = response(login);
    const privateData = response(admin?'/api/bookings':'/api/users/me');
    await page.click(button);
    assert.equal((await success).status(),200);
    await page.waitForURL(origin+(admin?'/admin.html':'/vehicles.html'));
    assert.equal((await privateData).status(),200);
    if (admin) {
      await page.evaluate(()=>{
        bookingsCache.push({id:998,endDateTime:'2020-01-01T00:00:00'});
        manageTrip(998,'return');
      });
      const windows=await page.evaluate(()=>{
        const trip={startDateTime:'2026-12-18T10:00:00',endDateTime:'2026-12-18T15:00:00'};
        return ['09:29','09:30','10:00','15:00'].map(t=>{
          const hint=pickupHint(trip,Date.parse('2026-12-18T'+t+':00+05:30'));
          return hint.blocked?'blocked':hint.early?'early':'regular';
        });
      });
      assert.deepEqual(windows,['blocked','early','regular','blocked']);
      await page.fill('dialog.trip-panel input[name=rate]','50');
      assert.match(await page.innerText('dialog.trip-panel output'),/Estimate ₹[1-9]/);
      assert.equal(await page.inputValue('dialog.trip-panel input[name=amount]'),'0');
      await page.keyboard.press('Escape');
      await page.locator('#sessionPanel summary').click();
      await page.waitForSelector('#factorSetup:not([hidden])');
      await page.fill('#factorSetup input','fixture-only');
      await page.click('#factorSetup button');
      await page.waitForSelector('#factorQR:visible');
      assert.ok(await page.locator('#factorQR').evaluate(c=>{
        const pixels=c.getContext('2d').getImageData(0,0,c.width,c.height).data;
        return c.width===c.height && pixels[0]===255 && pixels.some((v,i)=>i%4===0 && v===0);
      }));
      assert.ok(await page.isVisible('#factorSecret'));
      await page.waitForSelector('#sessionEvents li');
      await page.locator('#sessionPanel summary').click();
      await page.locator('.desk-nav a[href="#business"]').click();
      await page.waitForSelector('#business[open]');
      await page.waitForSelector('#reportCards strong');
      assert.equal(await page.locator('#reportTrend tbody tr').count(),6);
      assert.ok(await page.locator('#business').evaluate(el=>el.scrollWidth<=el.clientWidth+2));
      const metrics=await page.evaluate(()=>{
        const b={paidAt:'2026-01-31',pickedUpAt:'2026-02-01',returnedAt:'2026-02-02',totalAmount:300,
          lateFeeRupees:40,depositRupees:500,bikeName:'Test',bikeId:3};
        const result=rentalReport('2026-02',[b,{status:'CANCELLED'}],[{day:'2026-02-01',cost:20.15}]);
        return [result.months.at(-2).revenue,result.months.at(-1).profit,result.top[0].count,reportCsv([['=1']]).includes("'=1")];
      });
      assert.deepEqual(metrics,[30000,1985,1,true]);
      for(const format of ['CSV','PDF']) {
        const pending=page.waitForEvent('download');
        await page.click('#report'+format);
        const download=await pending;
        assert.ok(download.suggestedFilename().endsWith('.'+format.toLowerCase()));
        assert.equal(await download.failure(),null);
      }
      await page.locator('#planningPanel summary').click();
      await page.waitForSelector('#fleetAnalysis h3');
      assert.match(await page.innerText('#fleetAnalysis'),/Review sentiment/);
      assert.equal(await page.locator('#fleetAnalysis button').count(),0);
      assert.ok(await page.locator('#fleetAnalysis').evaluate(el=>el.scrollWidth<=el.clientWidth+1));
      assert.equal(await page.locator('h1').count(),1);
      const refreshed=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/bookings');
      await page.click('#tripSchedule summary');
      await (await refreshed).finished();
      await page.route('**/api/bookings/manage/456/inspection/pickup',route=>route.fulfill({status:204}));
      await page.evaluate(()=>{
        bookingsCache.push({id:456,status:'APPROVED'});
        return inspectRide(456,false);
      });
      await page.setInputFiles('dialog input[type=file]',{name:'bike.png',mimeType:'image/png',buffer:await page.screenshot()});
      await page.waitForSelector('dialog img');
      await page.getByText('Remove photo',{exact:true}).click();
      assert.equal(await page.locator('dialog img').count(),0);
      await page.keyboard.press('Escape');
      await page.evaluate(()=>{
        const item={id:456,bikeName:'Ride',status:'APPROVED',startDateTime:'2020-01-01T10:00:00',endDateTime:'2020-01-01T11:00:00'};
        schedule.update([item,{...item,id:457,pickedUpAt:item.startDateTime},{...item,id:458,status:'COMPLETED'}]);
      });
      await page.click('#scheduleViews button:last-child');
      assert.equal(await page.locator('#scheduleRows article').count(),1);
      assert.match(await page.innerText('#scheduleRows'),/#457/);
      assert.ok(await page.locator('#tripSchedule').evaluate(el=>el.scrollWidth<=el.clientWidth+2));
      await page.locator('.logout-btn').evaluate(button=>button.click());
      await page.waitForURL('**/account.html?mode=admin',{waitUntil:'domcontentloaded'});
    } else {
      assert.equal(await page.evaluate(()=>typeof calendarPanel.ontoggle),'function');
      assert.equal(await page.evaluate(()=>changeControls({status:'APPROVED'})),'');
      assert.match(await page.evaluate(()=>changeControls({status:'PENDING',id:1,date:localToday()})),/Save date/);
      await page.goto(origin+'/index.html',{waitUntil:'domcontentloaded'});
      await page.evaluate(()=>document.fonts.ready);
      const bounds=await page.locator('.find-ride').evaluate(form=>{
        const a=form.querySelector('select').getBoundingClientRect();
        const b=form.querySelector('button').getBoundingClientRect();
        const box=form.getBoundingClientRect();
        if(box.width<240||box.height>90||box.right>innerWidth||a.right>b.left||form.scrollWidth>form.clientWidth+1) throw Error("Search layout "+JSON.stringify([box,a,b,form.scrollWidth,form.clientWidth]));
        return box.height<=90 && box.left>=0 && box.right<=innerWidth && a.right<=b.left &&
          a.top<b.bottom && b.top<a.bottom && form.scrollWidth<=form.clientWidth+1;
      });
      assert.ok(bounds,'Budget and search should fit one row at '+width);
      await page.selectOption('.find-ride select','500');
      let attempts=0;
      await page.route('**/api/bikes',route=>{
        attempts++;
        if(attempts===1)return route.fulfill({status:502});
        return route.fulfill({json:[]});
      });
      await page.click('.find-ride button');
      await page.waitForURL('**/vehicles.html?budget=500');
      await page.waitForFunction(()=>document.getElementById('bikeContainer').textContent.includes('No vehicles have been added'));
      assert.equal(attempts,2);
      await page.unroute('**/api/bikes');
      assert.equal(await page.inputValue('#dailyLimit'),'500');
      assert.equal(await page.evaluate(()=>explore.matches({pricePerDay:600,available:true})),false);
      await page.click('#clearLimits');
      assert.equal(await page.inputValue('#dailyLimit'),'');
      assert.match(await page.evaluate(()=>rides.actions({id:1,bikeId:2,status:'COMPLETED'})),/Book again/);
      assert.match(await page.evaluate(()=>explore.timeline({status:'APPROVED'})),/aria-current="step"/);
      await page.evaluate(()=>{
        bikes=[1,2].map(id=>({id,name:'Test '+id,type:'Bike',pricePerDay:200,available:true,imageUrl:'/test.jpg'}));
        renderBikes();
        document.querySelector('[data-photo]').click();
      });
      await page.click('#photoZoom');
      await page.waitForSelector('#ridePhoto.magnified');
      await page.click('#photoNext');
      await page.keyboard.press('Escape');
      await page.waitForSelector('#recentRides a');
      if(width<=700){
        assert.ok(await page.evaluate(()=>{
          const toolbar=document.querySelector('#mobileFleetToolbar');
          const card=document.querySelector('#bikeContainer article');
          const tools=card.querySelector('.ride-tools');
          return toolbar.offsetHeight>0 && toolbar.getBoundingClientRect().bottom<=card.getBoundingClientRect().top &&
            toolbar.scrollWidth<=toolbar.clientWidth+1 && tools.scrollWidth<=tools.clientWidth+1 &&
            tools.getBoundingClientRect().bottom+8<=card.querySelector('.vehicle-card-actions').getBoundingClientRect().top;
        }),'Inline controls and separated booking buttons');
        for(const kind of ['Filter','Sort']){
          await page.click('#mobile'+kind+'Button');
          await page.waitForSelector('#mobile'+kind+'Sheet[aria-hidden="false"]');
          await page.click('#mobile'+kind+'Sheet .mobile-fleet-sheet-close');
        }
      }
      let perBike=0;
      await page.route('**/api/bookings/fleet-availability**',route=>{
        const params=new URL(route.request().url()).searchParams;
        if(params.get('duration')==='3')return route.fulfill({status:503});
        return route.fulfill({json:params.get('daily')==='true'?[1]:[2]});
      });
      await page.route('**/api/bikes/*/availability**',route=>{
        perBike++;
        const url=new URL(route.request().url());
        if(url.pathname.includes('/2/') && url.searchParams.get('durationDays')==='3')return route.abort();
        const first=url.pathname.includes('/1/');
        return route.fulfill({json:url.pathname.endsWith('/daily')?{available:first}:{pickupSlots:[{available:!first}]}});
      });
      await page.evaluate(()=>bikes.forEach(b=>b.pricePerHour=50));
      await page.click('#tripSearch summary');
      const next=await page.evaluate(()=>pickupDay(1));
      await page.fill('#tripDate',next);
      await page.fill('#tripLength','2');
      const checkTrip=async id=>{
        await page.click('#tripFilter button[type=submit]');
        await page.waitForFunction(id=>filteredVehicles().length===1 && filteredVehicles()[0].id===id,id);
      };
      await checkTrip(2);
      await page.selectOption('#tripUnit','Days');
      await checkTrip(1);
      assert.equal(perBike,0);
      assert.ok(await page.locator('#tripFilter').evaluate(el=>el.scrollWidth<=el.clientWidth+1));
      await page.evaluate(()=>openBookingModal(1));
      assert.equal(await page.inputValue('#pickupDate'),next);
      assert.equal(await page.inputValue('#durationDays'),'2');
      assert.ok(await page.isChecked('#rentalDaily'));
      await page.evaluate(()=>closeBookingModal());
      await page.fill('#tripLength','3');
      await page.click('#tripFilter button[type=submit]');
      await page.waitForFunction(()=>document.querySelector('#tripResult').textContent.includes('retry'));
      assert.deepEqual(await page.evaluate(()=>filteredVehicles().map(b=>b.id)),[1]);
      assert.match(await page.evaluate(()=>rides.actions({id:1,bikeId:2,status:'COMPLETED'})),/Rate ride/);
      assert.match(await page.evaluate(()=>tripHistory({returnedAt:'2026-12-18T14:00',depositRupees:100})),/refund pending/);
      await page.click('#tripClear');
      assert.equal(await page.evaluate(()=>filteredVehicles().length),2);
      await page.route('**/api/bookings/my',route=>{
        const base={bikeId:1,bikeName:'Demo',rentalType:'DAILY',durationDays:1,date:'2099-01-01',startDateTime:'2099-01-01T10:00:00',endDateTime:'2099-01-02T10:00:00',totalAmount:200};
        return route.fulfill({json:[
          {...base,id:101,status:'PENDING'},
          {...base,id:102,status:'APPROVED',paidAt:base.startDateTime,pickedUpAt:base.startDateTime,depositRupees:500},
          {...base,id:103,status:'COMPLETED',paidAt:base.startDateTime,returnedAt:base.endDateTime,lateFeeRupees:50}
        ]});
      });
      assert.equal(await page.locator('#my-bookings,#booking-status,#bookingLookupForm').count(),0);
      const errors=[];
      page.on('pageerror',e=>errors.push(e.message));
      await page.click('.booking-help-link');
      await page.waitForURL('**/my-bookings.html');
      await page.waitForSelector('#myBookingsContent:not([hidden])');
      assert.equal(await page.locator('#bikeContainer').count(),0);
      assert.equal(await page.locator('h1').innerText(),'My Bookings');
      await page.waitForSelector('#rideDashboard');
      assert.match(await page.innerText('.dashboard-summary'),/₹450/);
      assert.match(await page.innerText('.ride-clock'),/Return in/);
      assert.ok(await page.locator('#rideDashboard').evaluate(el=>el.scrollWidth<=el.clientWidth+1));
      for(const [name,count] of [['Active',1],['Upcoming',1],['History',1],['To review',1],['Invoices',2],['Saved',0],['All',3]]){
        await page.click('[data-view="'+name+'"]');
        assert.equal(await page.locator('#myBookingsList article:visible').count(),count);
        if(name==='To review') assert.match(await page.innerText('#myBookingsList'),/Rate ride/);
      }
      await page.route('**/api/bookings/102',route=>route.fulfill({json:{id:102,bikeName:'Demo',status:'APPROVED',date:'2099-01-01',rentalType:'DAILY',durationDays:1,totalAmount:200}}));
      await page.click('[data-view="Active"]');
      await page.click('.my-booking-card:visible .booking-detail-btn');
      await page.waitForSelector('#bookingLookupResult .lookup-grid');
      assert.match(await page.innerText('#bookingLookupResult'),/#102/);
      assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
      await page.goto(origin+'/vehicles.html#my-bookings',{waitUntil:'commit'});
      await page.waitForURL('**/my-bookings.html#my-bookings');
      await page.waitForSelector('#rideDashboard');
      assert.deepEqual(errors,[]);
      await page.goto(origin+'/account.html');
      await page.click('#sessionPanel summary');
      await page.waitForSelector('#sessionEvents li');
      await page.click('#accountLogoutButton');
      await page.waitForSelector('#loginEmail');
    }
    assert.equal(await page.evaluate(()=>localStorage.getItem('bikeRentalAdminToken') || localStorage.getItem('bikeRentalUserToken')),null);
    console.log('Login and logout passed',width,admin?'admin':'customer');
  } finally { await context.close(); }
}
async function testInstall(browser){
  const fs=require('node:fs'),http=require('node:http');
  const types={'.js':'text/javascript','.html':'text/html','.css':'text/css','.png':'image/png','.webmanifest':'application/manifest+json'};
  let disconnected=false;
  const server=http.createServer((req,res)=>{
    if(disconnected){req.socket.destroy();return}
    const target=new URL(req.url,'http://localhost').pathname;
    const file=path.resolve(root,'.'+(target==='/'?'/index.html':target));
    if(!file.startsWith(root+path.sep)||!fs.existsSync(file)||!fs.statSync(file).isFile()){
      res.writeHead(404);res.end();return;
    }
    res.writeHead(200,{'Content-Type':types[path.extname(file)]||'application/octet-stream'});
    fs.createReadStream(file).pipe(res);
  });
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const start='http://127.0.0.1:'+server.address().port;
  const context=await browser.newContext({viewport:{width:375,height:820}});
  try{
    const page=await context.newPage();
    page.setDefaultTimeout(10000);
    await page.goto(start+'/about.html');
    await page.waitForFunction(()=>navigator.serviceWorker.controller!=null);
    const checks=await page.evaluate(async()=>{
      const manifest=await (await fetch('/manifest.webmanifest')).json();
      const icons=await Promise.all(manifest.icons.map(async icon=>{
        const img=new Image();img.src=icon.src;await img.decode();
        return img.naturalWidth+'x'+img.naturalHeight===icon.sizes;
      }));
      const cache=await caches.open('bikerental-offline-v1');
      return {icons,paths:(await cache.keys()).map(r=>new URL(r.url).pathname)};
    });
    assert.deepEqual(checks,{icons:[true,true,true],paths:['/offline.html']});
    for(const pageName of ['about','privacy','terms']){
      await page.goto(start+'/'+pageName+'.html');
      assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
    }
    for(const name of ['index','services','vehicles','my-bookings','vehicle','about','privacy','terms','account','admin']){
      const html=fs.readFileSync(path.join(root,name+'.html'),'utf8');
      for(const match of html.matchAll(/<(?:a|link|script|img)\b[^>]*?\b(?:href|src)="([^"]+)"/gi)){
        if(match[1].includes('$'))continue;
        const url=new URL(match[1],start+'/'+name+'.html');
        if(url.origin!==start)continue;
        const file=path.resolve(root,'.'+(url.pathname==='/'?'/index.html':url.pathname));
        assert.ok(fs.existsSync(file),name+' missing '+url.pathname);
        if(url.hash && url.hash!=='#' && url.pathname.endsWith('.html'))
          assert.ok(fs.readFileSync(file,'utf8').includes('id="'+url.hash.slice(1)+'"'),name+' missing '+url.pathname+url.hash);
      }
    }
    disconnected=true;
    await context.setOffline(true);
    await page.goto(start+'/vehicles.html');
    assert.equal(await page.textContent('h1'),"You're offline");
    disconnected=false;
    await context.setOffline(false);
    await page.goto(start+'/terms.html');
    assert.equal(await page.textContent('h1'),'Terms of use');
    console.log('Install metadata, links, offline navigation and reconnect passed');
  }finally{await context.close();server.close()}
}

(async()=>{
  const browser=await chromium.launch({channel:'chrome',headless:true});
  try {
    await testInstall(browser);
    for(const width of [1366,375]) for(const admin of [false,true]) await exercise(browser,width,admin);
  } finally { await browser.close(); }
})().catch(error=>{console.error(error);process.exitCode=1;});

