// Generated media only. Shared rate limit covers every concurrent range/window request.
import fs from 'node:fs';
import http from 'node:http';
import {createHash} from 'node:crypto';
const file=process.argv[2],size=fs.statSync(file).size;
const host=process.env.YOINK_TV_FIXTURE_HOST||'10.0.2.2',port=Number(process.env.YOINK_TV_FIXTURE_PORT||8898);
const rate=Number(process.env.YOINK_TV_FIXTURE_RATE||1048576),piece=1048576;
function encode(v){if(Buffer.isBuffer(v))return Buffer.concat([Buffer.from(v.length+':'),v]);if(typeof v==='string')return encode(Buffer.from(v));if(typeof v==='number')return Buffer.from(`i${v}e`);if(Array.isArray(v))return Buffer.concat([Buffer.from('l'),...v.map(encode),Buffer.from('e')]);return Buffer.concat([Buffer.from('d'),...Object.keys(v).sort().flatMap(k=>[encode(k),encode(v[k])]),Buffer.from('e')]);}
const data=fs.readFileSync(file),hashes=[];for(let p=0;p<size;p+=piece)hashes.push(createHash('sha1').update(data.subarray(p,Math.min(p+piece,size))).digest());
const torrent=encode({'url-list':[`http://${host}:${port}/paced.mp4`],info:{length:size,name:'Paced-colour-bars.mp4','piece length':piece,pieces:Buffer.concat(hashes)}});
let scheduled=0;
async function pace(n){const now=performance.now(),at=Math.max(scheduled,now);scheduled=at+n*1000/rate;const pause=at-now;if(pause>0)await new Promise(r=>setTimeout(r,pause));}
http.createServer(async(req,res)=>{
 if(req.url==='/paced.torrent'){res.writeHead(200,{'Content-Type':'application/x-bittorrent'});res.end(torrent);return;}
 if(req.url!=='/paced.mp4'){res.writeHead(404).end();return;}
 const m=req.headers.range?/^bytes=(\d+)-(\d*)$/.exec(req.headers.range):null;
 let start=m?Number(m[1]):0,end=m&&m[2]?Math.min(Number(m[2]),size-1):size-1;
 if(start>end||start>=size){res.writeHead(416).end();return;}
 res.writeHead(m?206:200,{'Content-Type':'video/mp4','Accept-Ranges':'bytes','Content-Length':end-start+1,...(m?{'Content-Range':`bytes ${start}-${end}/${size}`}:{})});
 if(req.method==='HEAD'){res.end();return;}
 let closed=false;res.on('close',()=>closed=true);
 for(let p=start;p<=end&&!closed;){const n=Math.min(32768,end-p+1);await pace(n);if(closed)break;if(!res.write(data.subarray(p,p+n)))await new Promise(r=>{res.once('drain',r);res.once('close',r);});p+=n;}
 if(!closed)res.end();
}).listen(port,'0.0.0.0',()=>console.log(`Paced fixture: ${size} bytes, shared ${rate} bytes/sec; http://${host}:${port}/paced.torrent`));
