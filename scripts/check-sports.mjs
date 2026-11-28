import http from 'node:http';
import fs from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {webkit} from 'playwright';
import assert from 'node:assert/strict';
const assets=fileURLToPath(new URL('../app/src/main/assets',import.meta.url));
const now=Date.now(),team=(id,name)=>({id,name,short:name,logo:`https://a.espncdn.com/i/teamlogos/soccer/500/${id}.png`});
const teams=[team('359','Arsenal'),team('363','Chelsea'),team('382','Manchester City'),team('331','Brighton & Hove Albion')];
const event=(id,home,away,state,start,competition='English Premier League')=>({id,home,away,state,start,date:new Date(start).toISOString(),competition,homeScore:'1',awayScore:'0',clock:"23'",status:'Live',matchedChannels:2});
const leagues=[{id:'eng.1',name:'Premier League'},{id:'eng.2',name:'Championship'},{id:'esp.1',name:'La Liga'},{id:'ger.1',name:'Bundesliga'},{id:'ita.1',name:'Serie A'},{id:'fra.1',name:'Ligue 1'}];
const live={...event('10001',teams[0],teams[1],'in',now-60000),broadcasts:[{name:'Paramount+',region:'us',language:'en'}]},future=event('10002',teams[0],teams[2],'pre',now+2*86400000,'UEFA Champions League');
let remotePlayback=false;
let prefs={},playCount=0,delay=0,generation=0,refreshed=0,fail=false;
const state=()=>({favorites:{},episodeSaves:{},seen:{},progress:{},transfers:[],settings:{},playlists:[],carousels:[],sportsPreferences:prefs});
async function api(method,args={}){
 if(method==='state')return state();
 if(method==='browse')return {items:[]};
 if(method==='phoneRemoteQr')return {image:'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAQAAAACCAIAAADwyuo0AAAAD0lEQVR4nGNg+P8fgZA5AMdSD/GY9jAcAAAAAElFTkSuQmCC'};
 if(method==='playback')return remotePlayback?{open:true,playing:true,live:true,name:'Fixture match',sports:{event:'10001'},seekable:false}:{open:false};
 if(method==='sportsTeams')return {teams:teams.map(t=>({...t,league:'eng.1'})),unavailable:[]};
 if(method==='sportsBoard')return {leagues,league:args.league||'eng.1',teams,events:args.view==='upcoming'?[live,future,...Array.from({length:12},(_,i)=>({...future,id:'20'+i}))]:[live,...Array.from({length:10},(_,i)=>({...future,id:'30'+i}))],team:args.team||'',view:args.view,warnings:[],stale:false,channelCount:20,guideReady:true};
 if(method==='sportsPreferences'){prefs={team:args.team,league:args.league};return prefs;}
 if(method==='sportsChannels')return {event:args.event?live:null,channels:[{id:'good',name:'Match channel',country:'GB',countryName:'United Kingdom',languageName:'English',source:'Generated fixture',matched:!!args.event},{id:'other',name:'Other sports channel',country:'ES',countryName:'Spain',languageName:'Spanish',source:'Generated fixture',matched:false}],matched:args.event?1:0,count:2,updated:now,guides:4,errors:[]};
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
 await page.goto(base);await page.getByText('Watch anything.',{exact:true}).waitFor();await page.waitForFunction(()=>document.activeElement.id==='homeSearch');
 await page.locator('[data-tab=sports]').focus();await page.keyboard.press('Enter');
 await page.waitForFunction(()=>document.activeElement.dataset.key==='sports-match-10001');
 assert.equal(await page.getByRole('button',{name:'Watch Now',exact:true}).count(),1);
 await page.keyboard.press('ArrowRight');await page.waitForFunction(()=>document.activeElement.dataset.key==='sports-match-300');
 for(let n=0;n<8;n++)await page.keyboard.press('ArrowRight');
 assert(await page.evaluate(()=>document.querySelector('#sportsRail').scrollLeft>0));
 await page.keyboard.press('ArrowUp');assert.equal(await page.evaluate(()=>document.activeElement.id),'sports-today');
 assert(await page.evaluate(()=>main.scrollTop===0&&main.scrollHeight<=main.clientHeight+1));
 await page.locator('[data-key=sports-match-10001]').focus();
  assert(await page.evaluate(()=>{const r=document.querySelector('#sportsRail'),c=r.querySelector('.sports-match');return c.getBoundingClientRect().top>=r.getBoundingClientRect().top&&c.getBoundingClientRect().bottom<=r.getBoundingClientRect().bottom&&r.scrollTop===0;}),'Complete compact cards must fit without vertical clipping');
 const before=playCount;await page.keyboard.press('Enter');await page.waitForFunction(()=>document.querySelector('#modal').hidden);assert.equal(playCount,before+1);
 await page.locator('#sportsTeam').click();await page.getByRole('button',{name:'Arsenal',exact:true}).click();
 await page.waitForFunction(()=>sportsTeam==='359'&&sportsView==='upcoming'&&document.querySelectorAll('.sports-match').length===14);
 assert.match(await page.locator('main').innerText(),/UEFA Champions League/);assert.equal(prefs.team,'359');
 await page.locator('#sportsLeague').click();await page.getByRole('button',{name:'La Liga',exact:true}).click();assert.equal(prefs.league,'esp.1');
 await page.evaluate(()=>sportsChannels('10001'));await page.waitForFunction(()=>document.activeElement.closest('.sports-channel')?.textContent.includes('Match channel'));
 assert.match(await page.locator('#sportsChannelResults').innerText(),/programme unconfirmed/);
 assert.match(await page.locator('#drawer').innerText(),/Paramount\+/);assert.match(await page.locator('#drawer').innerText(),/not a verified playable channel/);
 await page.keyboard.press('Escape');await page.locator('#sportsAllChannels').click();await page.getByRole('heading',{name:'Channels by country'}).waitFor();assert.match(await page.locator('#sportsChannelResults').innerText(),/United Kingdom/);assert.match(await page.locator('#sportsChannelResults').innerText(),/Spain/);
 await page.locator('#sportsChannelSearch').fill('Spanish');assert.equal(await page.locator('.sports-channel').count(),1);assert.match(await page.locator('#sportsChannelResults').innerText(),/Spanish · Spain/);await page.locator('#sportsChannelSearch').fill('');
 await page.getByRole('button',{name:'Refresh channels',exact:true}).click();await page.locator('#sportsChannelSearch').waitFor();assert.equal(refreshed,1);
 await page.keyboard.press('Escape');
 await page.evaluate(()=>{sportsView='today';return navigate('sports');});await page.waitForFunction(()=>document.activeElement.dataset.key==='sports-match-10001');
 delay=500;const old=playCount;await page.keyboard.press('Enter');await page.getByRole('button',{name:'Cancel',exact:true}).waitFor();await page.keyboard.press('Escape');await page.waitForTimeout(650);assert.equal(playCount,old);assert(await page.locator('#modal').isHidden());delay=0;
 fail=true;await page.locator('[data-key=sports-match-10001]').click();await page.locator('#sportsChannelSearch').waitFor();assert.match(await page.locator('#toast').innerText(),/No checked channel/);fail=false;
 await page.keyboard.press('Escape');await page.screenshot({path:'/tmp/yoink-fire-tools/sports-tv-fixture.png'});assert.deepEqual(errors,[]);await page.close();
 for(const viewport of [{width:320,height:690},{width:390,height:844},{width:430,height:932},{width:852,height:393}]){
  remotePlayback=viewport.width!==430;
  const p=await browser.newPage({viewport,isMobile:true,hasTouch:true});const errs=[];p.on('pageerror',e=>errs.push(e.message));
  await p.goto(`${base}/remote.html#fixture-pairing`);await p.getByText('Watch anything.',{exact:true}).waitFor();await p.locator('[data-tab=sports]').click();await p.locator('.sports-match').first().waitFor();
  await p.locator('#sportsTeam').click();await p.locator('#modal').getByRole('button',{name:'Brighton & Hove Albion',exact:true}).click();await p.waitForFunction(()=>sportsTeam==='331'&&document.querySelector('.sports-grid'));await p.evaluate(()=>{sportsData.teams.find(t=>t.id==='331').name='Inverness Caledonian Thistle Football Club';renderSports(true);});
  const geometry=await p.evaluate(()=>({page:document.documentElement.scrollWidth,body:document.body.scrollWidth,main:main.getBoundingClientRect().width,width:innerWidth}));assert(geometry.page<=viewport.width+1&&geometry.body<=viewport.width+1&&geometry.main<=viewport.width+1,JSON.stringify(geometry));
  const scroll=await p.evaluate(()=>{const strip=document.querySelector('.sports-filters');strip.scrollLeft=10000;return {strip:strip.scrollLeft,main:main.scrollLeft,page:document.scrollingElement.scrollLeft};});assert.equal(scroll.main,0);assert.equal(scroll.page,0);if(viewport.width===320)assert(scroll.strip>0,'Filters must scroll independently on a narrow phone');
  assert(await p.evaluate(()=>main.scrollHeight<=main.clientHeight+1&&main.scrollTop===0),'Sports must have no vertical page scrolling');
  const rail=await p.evaluate(()=>{const r=document.querySelector('#sportsRail');r.scrollLeft=10000;return{left:r.scrollLeft,top:main.scrollTop,tools:document.querySelector('.sports-toolbar').getBoundingClientRect().top};});assert(rail.left>0&&rail.top===0);
  const timer=await p.locator('[data-countdown="10002"]').innerText();await p.waitForFunction(old=>document.querySelector('[data-countdown="10002"]').textContent!==old,timer,{timeout:7000});
  const nav=await p.locator('nav button').count();assert.equal(nav,4);
  assert(await p.evaluate(()=>[...document.querySelectorAll('.sports-match-actions')].every(row=>row.scrollWidth<=row.clientWidth+1)),'Match buttons must fit inside each card');
  assert(await p.evaluate(()=>{const r=document.querySelector('#sportsRail'),c=r.querySelector('.sports-match');return c.getBoundingClientRect().top>=r.getBoundingClientRect().top&&c.getBoundingClientRect().bottom<=r.getBoundingClientRect().bottom&&r.scrollTop===0;}),'Phone cards must fit completely');
  await p.screenshot({path:`/tmp/yoink-fire-tools/sports07-phone-${viewport.width}.png`});
  await p.evaluate(()=>document.querySelector('#sportsRail').scrollLeft=0);await p.locator('[data-key=sports-match-10001]').click();await p.waitForFunction(()=>document.querySelector('#modal').hidden);
  await p.screenshot({path:`/tmp/yoink-fire-tools/sports-phone-${viewport.width}.png`});await p.evaluate(()=>{sportsData.events=[];renderSports();});assert(await p.evaluate(()=>{const e=document.querySelector('.empty button').getBoundingClientRect(),r=document.querySelector('#sportsFixtures').getBoundingClientRect();return e.top>=r.top&&e.bottom<=r.bottom&&main.scrollTop===0;}),'Empty schedule action must remain visible');assert.deepEqual(errs,[]);await p.close();console.log(`PASS Sports phone ${viewport.width}x${viewport.height}`);
 }
 console.log('PASS Sports: fixed controls, compact horizontal cards, D-pad card movement and filter return, no vertical scrolling, live Watch Now, ticking kickoff countdown, league/team selection, country groups, anytime channels, active phone player layouts, refresh and cancellation');
}finally{await browser.close();server.close();}
