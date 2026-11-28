import http from 'node:http';
import fs from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {webkit} from 'playwright';
import assert from 'node:assert/strict';
const assets=fileURLToPath(new URL('../app/src/main/assets',import.meta.url));
const now=Date.now(),team=(id,name)=>({id,name,short:name,logo:`https://a.espncdn.com/i/teamlogos/soccer/500/${id}.png`});
const teams=[team('359','Arsenal'),team('363','Chelsea'),team('382','Manchester City'),team('331','Brighton & Hove Albion')];
const event=(id,home,away,state,start,competition='English Premier League')=>({id,home,away,state,start,date:new Date(start).toISOString(),competition,homeScore:'1',awayScore:'0',clock:"23'",status:'Live',matchedChannels:2});
const live=event('10001',teams[0],teams[1],'in',now-60000),future=event('10002',teams[0],teams[2],'pre',now+2*86400000,'UEFA Champions League');
let prefs={},playCount=0,delay=0,generation=0,refreshed=0,fail=false;
const state=()=>({favorites:{},episodeSaves:{},seen:{},progress:{},transfers:[],settings:{},playlists:[],carousels:[],sportsPreferences:prefs});
async function api(method,args={}){
 if(method==='state')return state();
 if(method==='browse')return {items:[]};
 if(method==='phoneRemoteQr')return {image:'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAQAAAACCAIAAADwyuo0AAAAD0lEQVR4nGNg+P8fgZA5AMdSD/GY9jAcAAAAAElFTkSuQmCC'};
 if(method==='playback')return {open:false};
 if(method==='sportsBoard')return {teams,events:args.view==='upcoming'?[live,future]:[live],team:args.team||'',view:args.view,warnings:[],stale:false,channelCount:20,guideReady:true};
 if(method==='sportsPreferences'){prefs={team:args.team};return prefs;}
 if(method==='sportsChannels')return {event:args.event?live:null,channels:[{id:'good',name:'Match channel',source:'Generated fixture',matched:!!args.event},{id:'other',name:'Other sports channel',source:'Generated fixture',matched:false}],matched:args.event?1:0,count:2,updated:now,guides:4,errors:[]};
 if(method==='sportsRefresh'){refreshed++;return {ok:true};}
 if(method==='cancelPlay'){generation++;return {ok:true};}
 if(method==='sportsPlay'){const token=++generation;if(delay)await new Promise(r=>setTimeout(r,delay));if(token!==generation)return {ok:false};if(fail)throw Error('No checked channel is playing right now.');playCount++;return {ok:true,channel:{name:'Match channel'}};}
 return {ok:true};
}
const server=http.createServer(async(req,res)=>{
 try{
  if(req.url==='/api'){let b='';for await(const c of req)b+=c;const {method,args}=JSON.parse(b);try{res.setHeader('Content-Type','application/json');res.end(JSON.stringify({result:await api(method,args)}));}catch(e){res.statusCode=400;res.end(JSON.stringify({error:e.message}));}return;}
  const path=req.url==='/'?'index.html':req.url.slice(1);if(!['index.html','remote.html','app.js','sports.js','style.css'].includes(path)){res.writeHead(404).end();return;}
  res.setHeader('Content-Type',path.endsWith('.html')?'text/html':path.endsWith('.js')?'application/javascript':'text/css');res.end(await fs.readFile(`${assets}/${path}`));
 }catch(e){res.writeHead(500).end(String(e));}
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));const base=`http://127.0.0.1:${server.address().port}`;
const browser=await webkit.launch({headless:true});
try{
 const page=await browser.newPage({viewport:{width:960,height:540}}),errors=[];page.on('pageerror',e=>errors.push(e.message));
 await page.exposeFunction('__fixtureSports',api);
 await page.addInitScript(()=>window.Yoink={request:async(id,method,args)=>{try{const result=await window.__fixtureSports(method,JSON.parse(args));window.resolveNative(id,result,null);}catch(e){window.resolveNative(id,null,e.message);}}});
 await page.goto(base);await page.getByText('Watch anything.',{exact:true}).waitFor();
 await page.locator('[data-tab=sports]').focus();await page.keyboard.press('Enter');
 await page.waitForFunction(()=>document.activeElement.dataset.key==='sports-match-10001');
 const before=playCount;await page.keyboard.press('Enter');await page.waitForFunction(()=>document.querySelector('#modal').hidden);assert.equal(playCount,before+1);
 await page.locator('#sportsTeam').click();await page.getByRole('button',{name:'Arsenal',exact:true}).click();
 await page.waitForFunction(()=>sportsTeam==='359'&&sportsView==='upcoming'&&document.querySelectorAll('.sports-match').length===2);
 assert.match(await page.locator('main').innerText(),/UEFA Champions League/);assert.equal(prefs.team,'359');
 await page.evaluate(()=>sportsChannels('10001'));await page.waitForFunction(()=>document.activeElement.closest('.sports-channel')?.textContent.includes('Match channel'));
 assert.match(await page.locator('#sportsChannelResults').innerText(),/programme unconfirmed/);
 await page.getByRole('button',{name:'Refresh channels',exact:true}).click();await page.locator('#sportsChannelSearch').waitFor();assert.equal(refreshed,1);
 await page.keyboard.press('Escape');
 await page.evaluate(()=>{sportsView='today';return navigate('sports');});await page.waitForFunction(()=>document.activeElement.dataset.key==='sports-match-10001');
 delay=500;const old=playCount;await page.keyboard.press('Enter');await page.getByRole('button',{name:'Cancel',exact:true}).waitFor();await page.keyboard.press('Escape');await page.waitForTimeout(650);assert.equal(playCount,old);assert(await page.locator('#modal').isHidden());delay=0;
 fail=true;await page.locator('[data-key=sports-match-10001]').click();await page.locator('#sportsChannelSearch').waitFor();assert.match(await page.locator('#toast').innerText(),/No checked channel/);fail=false;
 await page.keyboard.press('Escape');await page.screenshot({path:'/tmp/yoink-fire-tools/sports-tv-fixture.png'});assert.deepEqual(errors,[]);await page.close();
 for(const viewport of [{width:320,height:690},{width:390,height:844},{width:430,height:932},{width:852,height:393}]){
  const p=await browser.newPage({viewport,isMobile:true,hasTouch:true});const errs=[];p.on('pageerror',e=>errs.push(e.message));
  await p.goto(`${base}/remote.html#fixture-pairing`);await p.getByText('Watch anything.',{exact:true}).waitFor();await p.locator('[data-tab=sports]').click();await p.locator('.sports-match').first().waitFor();
  await p.locator('#sportsTeam').click();await p.locator('#modal').getByRole('button',{name:'Brighton & Hove Albion',exact:true}).click();await p.waitForFunction(()=>sportsTeam==='331'&&document.querySelector('.sports-grid'));
  const geometry=await p.evaluate(()=>({page:document.documentElement.scrollWidth,body:document.body.scrollWidth,main:main.getBoundingClientRect().width,width:innerWidth}));assert(geometry.page<=viewport.width+1&&geometry.body<=viewport.width+1&&geometry.main<=viewport.width+1,JSON.stringify(geometry));
  const scroll=await p.evaluate(()=>{const strip=document.querySelector('.sports-filters');strip.scrollLeft=10000;return {strip:strip.scrollLeft,main:main.scrollLeft,page:document.scrollingElement.scrollLeft};});assert.equal(scroll.main,0);assert.equal(scroll.page,0);if(viewport.width===320)assert(scroll.strip>0,'Filters must scroll independently on a narrow phone');
  const nav=await p.locator('nav button').count();assert.equal(nav,4);
  assert(await p.evaluate(()=>[...document.querySelectorAll('.sports-match-actions')].every(row=>row.scrollWidth<=row.clientWidth+1)),'Match buttons must fit inside each card');
  await p.locator('[data-key=sports-match-10001]').click();await p.waitForFunction(()=>document.querySelector('#modal').hidden);
  await p.screenshot({path:`/tmp/yoink-fire-tools/sports-phone-${viewport.width}.png`});assert.deepEqual(errs,[]);await p.close();console.log(`PASS Sports phone ${viewport.width}x${viewport.height}`);
 }
 console.log('PASS Sports: native bridge and phone API, default Watch focus, team schedules across competitions, remembered team, guide/unconfirmed distinction, refresh, cancellation, broken-source recovery and four-tab containment');
}finally{await browser.close();server.close();}
