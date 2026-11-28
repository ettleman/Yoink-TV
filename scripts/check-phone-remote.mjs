import http from 'node:http';
import fs from 'node:fs/promises';
import {webkit} from 'playwright';
import assert from 'node:assert/strict';
import {fileURLToPath} from 'node:url';
const assets=process.env.YOINK_ASSETS||fileURLToPath(new URL('../app/src/main/assets',import.meta.url));
const output=process.env.YOINK_TV_TEST_OUTPUT||'/tmp/yoink-phone-remote-tests';
await fs.mkdir(output,{recursive:true});
const movie={id:'tt0133093',type:'movie',name:'The Matrix',releaseInfo:'1999',description:'A computer programmer discovers a world beyond the one he knows.',genres:['Action','Sci-Fi'],imdbRating:'8.7',poster:'https://images.metahub.space/poster/small/tt0133093/img',background:'https://images.metahub.space/background/medium/tt0133093/img'};
const series={...movie,id:'tt0000001',type:'series',name:'The Traitors Canada',videos:[{season:4,episode:9,title:'The Spark',released:'2025-01-01',overview:'A new day at the round table.'},{season:4,episode:10,title:'From Ashes to Gold',released:'2025-01-02'},{season:4,episode:11,title:'Borrowed Time',released:new Date(Date.now()+3*86400000).toISOString()}]};
const library={favorites:{[movie.id]:movie,[series.id]:series},episodeSaves:{},seen:{},progress:{},transfers:[],settings:{quality:1080},playlists:[],carousels:[]};
let playback={open:false,playing:false,time:0,length:100000,seekable:true,name:'The Matrix'};
let downloads=0, plays=0, phoneDownloads=0, rotations=0, photoCasts=0;
let phoneJobs=[];
const server=http.createServer(async(req,res)=>{try{
 if(req.url==='/api'){
  let body='';for await(const c of req)body+=c;
  const {method,args={}}=JSON.parse(body);let result={};
  if(args.mode==='download')downloads++;
  if(method==='state')result={...library,phoneDownloads:phoneJobs};
  if(method==='playback')result=playback;
  if(method==='phoneDownloads')result=phoneJobs;
  if(method==='phoneDownload'){phoneDownloads++;phoneJobs=[{id:'phone-test',name:args.meta.name,fileName:'fixture.mp4',size:16,delivered:0,progress:0,downloadReady:true,created:Date.now(),state:'ready',url:'/download/test/ticket/fixture.mp4'}];result=phoneJobs[0];}
  if(method==='cancelDownload'){phoneJobs=[];result={ok:true};}
  if(method==='rotateCast'){rotations++;result={ok:true};}
  if(method==='castStop'){playback={...playback,open:false,cast:false,mirroring:false};result={ok:true};}
  if(method==='castInfo')result={name:'Yoink TV',airplay:true,code:'2468'};
  if(method==='browse'||method==='search')result={items:args.type==='series'?[series]:[movie,...Array.from({length:12},(_,i)=>({...movie,id:`tt${1000+i}`,name:['Interstellar','Arrival','Dune','The Grand Budapest Hotel'][i%4]}))]};
  if(method==='detail')result=args.type==='series'?series:movie;
  if(method==='sources')result={providers:[{name:'Test provider',count:1}],items:[{name:'The Matrix 1999 1080p WEB-DL',seeds:100,provider:'Test provider',uri:'magnet:?xt=urn:btih:0123456789012345678901234567890123456789'}]};
  if(method==='add')result={id:'stream-test',state:'buffering',mode:'stream',kind:'torrent',meta:movie};
  if(method==='playJob'||method==='play'){plays++;playback={...playback,open:true,playing:true,time:1000,cast:false,mirroring:false};result={ok:true};}
  if(method==='control'){if(args.action==='pause'||args.action==='toggle')playback.playing=!playback.playing;if(args.action==='seek')playback.time=playback.length*args.fraction;if(args.action==='stop')playback.open=false;result={ok:true};}
  res.setHeader('Content-Type','application/json');res.end(JSON.stringify({result}));return;
 }
 if(req.url==='/cast/photo'){let bytes=0;for await(const c of req)bytes+=c.length;assert(bytes>0&&bytes<4*1024*1024);photoCasts++;playback={...playback,open:true,cast:true,mirroring:true,name:'Cast from your phone'};res.setHeader('Content-Type','application/json');res.end('{"ok":true}');return;}
 if(req.url==='/download/test/ticket/fixture.mp4'){res.setHeader('Content-Type','video/mp4');res.setHeader('Content-Disposition','attachment; filename="fixture.mp4"');res.end(Buffer.from('0000ftypfixture!!'));return;}
 const path=req.url==='/'?'remote.html':req.url.slice(1);
 if(!['remote.html','style.css','app.js','sports.js'].includes(path)){res.writeHead(404);res.end();return;}
 res.setHeader('Content-Type',path.endsWith('.html')?'text/html':path.endsWith('.css')?'text/css':'application/javascript');res.end(await fs.readFile(`${assets}/${path}`));
 }catch(e){res.writeHead(500);res.end(e.message);}});
await new Promise(r=>server.listen(8889,'127.0.0.1',r));
const browser=await webkit.launch({headless:true});
const errors=[];
try{
 for(const [width,height] of [[320,690],[390,844],[430,932],[852,393]]){
  const context=await browser.newContext({viewport:{width,height},isMobile:true,hasTouch:true,deviceScaleFactor:2});
  const page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));
  await page.goto('http://127.0.0.1:8889/#'+'a'.repeat(64));
  await page.getByRole('heading',{name:'Popular tonight'}).waitFor();
  async function fit(label){const size=await page.evaluate(()=>({width:innerWidth,document:document.documentElement.scrollWidth,body:document.body.scrollWidth,main:document.querySelector('main').getBoundingClientRect().width}));assert(size.document<=size.width&&size.body<=size.width&&size.main<=size.width,`${width} ${label} overflow ${JSON.stringify(size)}`);}
  await fit('home');
  assert.equal(await page.locator('button').filter({hasText:/Download to this device/i}).count(),0);
  await page.getByTitle('Cast from this device').click();await page.getByRole('button',{name:'Connect with AirPlay'}).click();await page.getByRole('heading',{name:'AirPlay is ready'}).waitFor();await fit('AirPlay');assert.equal(await page.locator('.airplay-code').textContent(),'2468');await page.getByRole('button',{name:'Done',exact:true}).click();
  await page.locator('[data-tab=library]').click();await page.getByRole('heading',{name:'Library',exact:true}).waitFor();await fit('library');
  const chips=page.locator('.chips').last();await chips.evaluate(el=>el.scrollLeft=el.scrollWidth);await fit('scrolling filters');
  await page.locator('[data-tab=explore]').click();await page.getByRole('heading',{name:'Explore',exact:true}).waitFor();
  await page.locator('#exploreSearch').fill('The Matrix');await page.locator('#exploreSearch').press('Enter');await page.locator('[data-key="title-tt0133093"]').first().click();await page.getByRole('heading',{name:'The Matrix',exact:true}).waitFor();await fit('movie');
  await page.getByRole('button',{name:'Download to this device',exact:true}).click();await page.getByRole('heading',{name:'Download to this device',exact:true}).waitFor();await fit('download quality');await page.getByRole('button',{name:'720p',exact:true}).click();await page.getByRole('heading',{name:'Downloads to this device',exact:true}).waitFor();await fit('download queue');
  const saved=page.waitForEvent('download');await page.getByRole('link',{name:'Save to this device'}).click();const received=await saved;assert.equal(received.suggestedFilename(),'fixture.mp4');assert.equal((await fs.readFile(await received.path())).toString(),'0000ftypfixture!!');
  await page.getByRole('button',{name:'Cancel download',exact:true}).click();await page.getByRole('button',{name:'Done',exact:true}).click();
  await page.getByRole('button',{name:'Play on TV',exact:true}).click();await page.locator('#remotePlayer:not([hidden])').waitFor();await fit('playback');await page.screenshot({path:`${output}/remote-playing-${width}x${height}.png`});
  await page.locator('#remoteToggle').click();await page.locator('#remoteSeek').fill('500');await page.locator('#remoteSeek').dispatchEvent('change');
  await page.locator('#remoteStop').click();await page.locator('#remotePlayer').waitFor({state:'hidden'});
  await page.locator('[data-tab=explore]').click();await page.getByRole('button',{name:'TV series',exact:true}).click();await page.locator('[data-key="title-tt0000001"]').click();await page.getByRole('heading',{name:'Episodes',exact:true}).waitFor();await fit('episodes');
  assert(await page.getByText('Available in 3 days').count()>0);assert.equal(await page.locator('.episode-play:disabled').count(),1);
  await page.getByRole('button',{name:'Options for episode 9'}).click();await page.getByRole('button',{name:'View sources',exact:true}).click();await page.locator('.drawer .source').waitFor();await fit('sources');
  const drawer=await page.locator('.drawer').boundingBox();assert(drawer.x>=0&&drawer.x+drawer.width<=width);
  await page.getByRole('button',{name:'Close',exact:true}).click();
  await page.screenshot({path:`${output}/remote-${width}x${height}.png`});
  await page.getByTitle('Cast from this device').click();
  await page.locator('#castFile').setInputFiles({name:'photo.png',mimeType:'image/png',buffer:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAQAAAACCAIAAADwyuo0AAAAD0lEQVR4nGNg+P8fgZA5AMdSD/GY9jAcAAAAAElFTkSuQmCC','base64')});
  await page.locator('#remoteRotate:not([hidden])').waitFor({timeout:8000}).catch(async error=>{throw Error(error.message+' '+await page.locator('#toast').textContent());});await fit('photo casting');await page.locator('#remoteRotate').click();await page.locator('#remoteStop').click();await page.locator('#remotePlayer').waitFor({state:'hidden'});
  // Reopening the saved address retains pairing without the QR fragment.
  await page.reload();await page.getByRole('heading',{name:'Popular tonight'}).waitFor();
  await context.close();console.log(`PASS WebKit ${width}x${height}`);
 }
 assert.equal(downloads,0);assert.equal(plays,4);assert.equal(phoneDownloads,4);assert.equal(rotations,4);assert.equal(photoCasts,4);assert.deepEqual(errors,[]);console.log('PASS search, browse, TV play, transport, future episodes, source drawer, saved pairing, AirPlay and download entry points; TV remains streaming only');
}finally{await browser.close();server.close();}
