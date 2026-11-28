import http from 'node:http';
import fs from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {webkit} from 'playwright';
import assert from 'node:assert/strict';
const assets=fileURLToPath(new URL('../app/src/main/assets',import.meta.url));
const movie={id:'tt0133093',type:'movie',name:'The Matrix',description:'A generated catalogue fixture.',genres:['Action'],releaseInfo:'1999'};
const series={id:'tt0000001',type:'series',name:'TV navigation fixture',description:'Generated episode metadata.',videos:[{season:1,episode:1,title:'Watched',released:'2025-01-01'},{season:1,episode:2,title:'Next to watch',released:'2025-01-02'},{season:1,episode:3,title:'Season finale',released:'2025-01-03'},{season:2,episode:1,title:'Next season',released:'2025-02-01'},{season:2,episode:2,title:'Upcoming',released:'2099-01-01'}]};
const items=[movie,...Array.from({length:24},(_,i)=>({...movie,id:`tt${1000+i}`,name:`Film ${i+1}`}))];
const state={favorites:{[movie.id]:movie},episodeSaves:{},seen:{'tt0000001:1:1':{seen:true}},progress:{},transfers:[],settings:{autoplay:true},playlists:[],carousels:[]};
const plays=[];let delayDetail=0,delayAdd=0,cancellations=0,delayBrowse=0;
const server=http.createServer(async(req,res)=>{const path=req.url==='/'?'index.html':req.url.slice(1);if(!['index.html','style.css','app.js','sports.js'].includes(path)){res.writeHead(404);res.end();return;}res.setHeader('Content-Type',path.endsWith('.html')?'text/html':path.endsWith('.css')?'text/css':'application/javascript');res.end(await fs.readFile(`${assets}/${path}`));});
await new Promise(r=>server.listen(8890,'127.0.0.1',r));
const browser=await webkit.launch({headless:true});
const page=await browser.newPage({viewport:{width:960,height:540}});const errors=[];page.on('pageerror',e=>errors.push(e.message));
await page.exposeFunction('__fixtureApi',async(method,args)=>{
 if(method==='state')return state;
 if(method==='phoneRemoteQr')return {image:'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAQAAAACCAIAAADwyuo0AAAAD0lEQVR4nGNg+P8fgZA5AMdSD/GY9jAcAAAAAElFTkSuQmCC'};
 if(method==='browse'&&delayBrowse)await new Promise(r=>setTimeout(r,delayBrowse));
 if(method==='browse'||method==='search')return {items:args.type==='series'?[series]:items};
 if(method==='detail'){if(delayDetail)await new Promise(r=>setTimeout(r,delayDetail));return args.type==='series'?series:items.find(m=>m.id===args.id)||movie;}
 if(method==='sources')return {providers:[{name:'Fixture',count:2}],items:[{name:'Healthy 1080p fixture',seeds:100,provider:'Fixture'},{name:'Alternative 720p fixture',seeds:60,provider:'Fixture'}]};
 if(method==='cancelPlay'){cancellations++;return {ok:true};}
 if(method==='add'){if(delayAdd)await new Promise(r=>setTimeout(r,delayAdd));return {id:'stream-fixture',state:'buffering',mode:'stream',meta:args.meta};}
 if(method==='playJob'){plays.push(args.info);return {ok:true};}
 if(method==='favorite'){if(args.saved)state.favorites[args.meta.id]=args.meta;else delete state.favorites[args.meta.id];return state;}
 if(method==='seen'){if(args.seen)state.seen[args.key]={seen:true};else delete state.seen[args.key];return state;}
 return {ok:true};
});
await page.addInitScript(()=>{window.Yoink={request:async(id,method,input)=>{try{const args=JSON.parse(input);const result=await window.__fixtureApi(method,args);window.resolveNative(id,result,null);}catch(error){window.resolveNative(id,null,error.message);}}};});
const active=()=>page.evaluate(()=>({key:document.activeElement.dataset.key,id:document.activeElement.id,text:document.activeElement.textContent.trim()}));
async function selected(key){await page.waitForFunction(k=>document.activeElement.dataset.key===k,key);}
async function select(selector){await page.locator(selector).focus();await page.keyboard.press('Enter');}
try{
 await page.goto('http://127.0.0.1:8890/');await selected('title-tt0133093');
 assert.equal(await page.locator('main').evaluate(e=>e.scrollTop),0,'Opening Home starts at the complete logo');
 await page.locator('#homeRemoteQrImage:not([hidden])').waitFor();
 const qr=page.locator('#homeRemoteQr'),card=page.locator('#homeRemoteQrCard');
 const compact=await card.boundingBox();assert(compact.x<=12&&compact.y<=10&&compact.width===66);
 await page.locator('[data-tab=home]').focus();await page.keyboard.press('ArrowLeft');await page.waitForFunction(()=>document.activeElement.id==='homeRemoteQr');
 await page.waitForFunction(()=>document.querySelector('#homeRemoteQrCard').getBoundingClientRect().width>=219);
 assert.equal(await qr.getAttribute('aria-expanded'),'true');
 await page.keyboard.press('ArrowRight');assert.equal(await page.evaluate(()=>document.activeElement.dataset.tab),'home');
 await page.waitForFunction(()=>document.querySelector('#homeRemoteQrCard').getBoundingClientRect().width<=67);
 const scroll=await page.evaluate(()=>{const m=document.querySelector('main');m.scrollTop=m.scrollHeight;return m.scrollTop;});assert(scroll>0);
 const pinned=await qr.boundingBox();assert(pinned.x<=12&&pinned.y<=10);
 for(const route of ['explore','library','settings']){await page.evaluate(r=>navigate(r),route);assert(await qr.isHidden(),`QR must hide on ${route}`);}
 delayBrowse=250;
 await page.evaluate(()=>{navigate('home');document.querySelector('#homeRemoteQr').focus();});
 await page.waitForTimeout(400);assert.equal((await active()).id,'homeRemoteQr','Late catalogue results must not steal QR focus');
 delayBrowse=0;
 await page.locator('[data-tab=home]').focus();await page.evaluate(()=>navigate('home'));await selected('title-tt0133093');assert(await qr.isVisible());

 // Repeated Up must return all the way to the Home identity, not stop at a clipped search field.
 await page.evaluate(()=>{main.scrollTop=main.scrollHeight;focusElement(document.querySelector('#homeSearch'));});
 assert.equal(await page.locator('main').evaluate(e=>e.scrollTop),0);
 await page.keyboard.press('ArrowUp');
 assert.equal(await page.locator('main').evaluate(e=>e.scrollTop),0);
 const brand=await page.locator('.brand').boundingBox(),viewport=await page.locator('main').boundingBox();
 assert(brand.y>=viewport.y&&brand.y+brand.height<=viewport.y+viewport.height,'The complete Home logo must be visible after returning Up');
 await page.evaluate(()=>focusPage());await selected('title-tt0133093');
 await page.keyboard.press('ArrowRight');await selected('title-tt1000');
 await page.keyboard.press('Enter');await selected('detail-play');await page.keyboard.press('Enter');await page.waitForFunction(()=>document.querySelector('#modal').hidden);
 assert.equal(plays.at(-1).meta.id,'tt1000');
 await page.evaluate(()=>window.onNative('playerMode',{mode:'closed'}));await selected('detail-play');
 delayAdd=300;const beforeCancel=plays.length;await page.keyboard.press('Enter');await page.getByText('Connecting to the source…').waitFor();await page.keyboard.press('Escape');await page.waitForTimeout(500);assert.equal(plays.length,beforeCancel);assert.equal(cancellations,1);await page.keyboard.press('Enter');await page.getByText('Connecting to the source…').waitFor();await page.evaluate(()=>window.onNative('stopped',{}));await page.waitForTimeout(500);assert.equal(plays.length,beforeCancel);assert.equal(cancellations,2);delayAdd=0;
 await page.keyboard.press('Escape');await selected('title-tt1000');
 for(let i=0;i<9;i++)await page.keyboard.press('ArrowRight');const remembered=(await active()).key;const railScroll=await page.locator('.rail').evaluate(e=>e.scrollLeft);assert(railScroll>0);
 await page.keyboard.press('Enter');await selected('detail-play');await page.keyboard.press('Escape');await selected(remembered);assert(await page.locator('.rail').evaluate(e=>e.scrollLeft)>0);
 await select('[data-tab=explore]');await selected('title-tt0133093');
 await page.keyboard.press('ArrowUp');await page.keyboard.press('ArrowUp');assert.equal((await active()).id,'exploreSearch');
 await page.locator('#exploreSearch').fill('Matrix');await page.keyboard.press('Enter');await selected('title-tt0133093');
 await page.keyboard.press('Enter');await selected('detail-play');await page.keyboard.press('ArrowRight');assert.equal((await active()).text,'Saved');await page.keyboard.press('Enter');await page.waitForFunction(()=>document.activeElement.textContent.trim()==='Save to library');
 await page.keyboard.press('ArrowLeft');await selected('detail-play');
 await select('[data-key="detail-action-3"]');await page.locator('.source .primary').first().waitFor();await selected('source-0-play');await page.keyboard.press('Escape');await selected('detail-action-3');
 await page.keyboard.press('Escape');await selected('title-tt0133093');
 await page.getByRole('button',{name:'All genres',exact:true}).focus();await page.keyboard.press('Enter');await page.waitForFunction(()=>document.activeElement.classList.contains('active'));assert.equal((await active()).text,'All genres');await page.keyboard.press('Escape');
 await page.getByRole('button',{name:'TV series',exact:true}).focus();await page.keyboard.press('Enter');await selected('title-tt0000001');await page.keyboard.press('Enter');await selected('ep-tt0000001:1:2');
 await page.evaluate(()=>window.onNative('menu',{}));await page.waitForFunction(()=>document.activeElement.textContent.trim()==='Play');await page.keyboard.press('Escape');await selected('ep-tt0000001:1:2');
 await page.getByRole('button',{name:'Season 2',exact:true}).focus();await page.keyboard.press('Enter');await selected('ep-tt0000001:2:1');assert.equal(await page.locator('.episode-play:disabled').count(),1);
 const count=plays.length;
 await page.evaluate(m=>window.onNative('ended',{meta:m,season:1,episode:3}),series);assert.equal(plays.length,count+1);assert.equal(plays.at(-1).season,2);assert.equal(plays.at(-1).episode,1);await page.evaluate(info=>window.onNative('playing',info),plays.at(-1));await page.evaluate(()=>window.onNative('playerMode',{mode:'closed'}));await selected('ep-tt0000001:2:1');
 await page.evaluate(m=>window.onNative('ended',{meta:m,season:2,episode:1}),series);assert.equal(plays.length,count+1);
 state.settings.autoplay=false;await page.evaluate(m=>window.onNative('ended',{meta:m,season:1,episode:2}),series);assert.equal(plays.length,count+1);
 state.settings.autoplay=true;delayDetail=300;await page.evaluate(m=>{window.onNative('ended',{meta:m,season:1,episode:2});navigate('home');},series);await page.waitForTimeout(500);assert.equal(plays.length,count+1);
 await page.screenshot({path:process.env.YOINK_TV_UX_SCREENSHOT||'/tmp/yoink-tv-navigation.png'});
 assert.deepEqual(errors,[]);
 console.log('PASS TV keypad: two Select presses from title to playback; Play default; catalogue/card/scroll restoration; search results; save toggle; source Play; selected picker; next unwatched episode; episode menu; season change; autoplay across seasons; no autoplay for future/disabled/cancelled requests.');
}catch(error){console.log('Focus at failure:',await active());await page.screenshot({path:'/tmp/yoink-tv-navigation-failure.png'});throw error;}finally{await browser.close();server.close();}
