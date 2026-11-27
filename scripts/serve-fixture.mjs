// Development only. Creates original test media, never a film or TV download.
import createTorrent from 'create-torrent';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import {spawnSync} from 'node:child_process';
import {Transform} from 'node:stream';
import {createHash} from 'node:crypto';

const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'yoink-tv-fixture-'));
const filename = 'Yoink-TV-test.mp4';
const file = path.join(directory, filename);
const host = process.env.YOINK_TV_FIXTURE_HOST || '10.0.2.2';
const port = Number(process.env.YOINK_TV_FIXTURE_PORT || 8898);
const encoded = spawnSync('ffmpeg', ['-hide_banner','-loglevel','error','-f','lavfi','-i','testsrc2=size=1280x720:rate=25','-f','lavfi','-i','sine=frequency=440:sample_rate=48000','-t','24','-c:v','libx264','-preset','ultrafast','-b:v','3M','-pix_fmt','yuv420p','-c:a','aac','-ac','2','-movflags','+faststart',file], {stdio:'inherit'});
if (encoded.status !== 0) throw Error('FFmpeg must be installed to generate the fixture.');
const torrent = await new Promise((resolve,reject) => createTorrent(file,{announceList:[],urlList:[`http://${host}:${port}/${filename}`]},(error,data)=>error?reject(error):resolve(data)));
http.createServer((request,response)=>{
  if(request.url==='/fixture.torrent') { response.writeHead(200,{'Content-Type':'application/x-bittorrent'});response.end(torrent);return; }
  if(request.url!==`/${filename}`) {response.writeHead(404).end();return;}
  const size=fs.statSync(file).size;let start=0,end=size-1;
  const range=request.headers.range;
  if(range) { const match=/^bytes=(\d+)-(\d*)$/.exec(range); if(!match){response.writeHead(416).end();return;}start=Number(match[1]);end=match[2]?Math.min(Number(match[2]),end):end;if(start>end||start>=size){response.writeHead(416).end();return;} }
  response.writeHead(range?206:200,{'Content-Type':'video/mp4','Accept-Ranges':'bytes','Content-Length':end-start+1,...(range?{'Content-Range':`bytes ${start}-${end}/${size}`}:{})});
  const slow=new Transform({transform(chunk,_,callback){setTimeout(()=>callback(null,chunk),60);}});
  const stream=fs.createReadStream(file,{start,end,highWaterMark:16384});stream.pipe(slow).pipe(response);response.on('close',()=>{stream.destroy();slow.destroy();});
}).listen(port,'0.0.0.0',()=>{
  console.log(`Fixture URL: http://${host}:${port}/fixture.torrent`);
  console.log(`SHA-256: ${createHash('sha256').update(fs.readFileSync(file)).digest('hex')}`);
  console.log('Use these as fixtureUrl and sha256 instrumentation arguments.');
});
