// An original video followed by deterministic test data, presented as an 8 GiB torrent.
// Neither this server nor the TV needs an 8 GiB media file on disk.
import fs from 'node:fs';
import http from 'node:http';
import {createHash} from 'node:crypto';
import {Readable} from 'node:stream';

const video = fs.readFileSync(process.argv[2]);
const host = process.env.YOINK_TV_FIXTURE_HOST || '10.0.2.2';
const port = Number(process.env.YOINK_TV_FIXTURE_PORT || 8897);
const pieceLength = 1024 * 1024, total = 8 * 1024 * 1024 * 1024;
// A valid 64-bit MP4 free box makes the large fixture a legal container.
// Random unframed trailing bytes make demuxers chase bogus multi-gigabyte boxes.
const freeBox = Buffer.alloc(16);
freeBox.writeUInt32BE(1, 0); freeBox.write('free', 4); freeBox.writeBigUInt64BE(BigInt(total - video.length), 8);
const pattern = Buffer.alloc(pieceLength);
for(let i=0;i<pattern.length;i++)pattern[i]=i%251;
function dataAt(position, count) {
  const buffer=Buffer.alloc(count);
  for(let n=0;n<count;) {const offset=(position+n)%pattern.length,take=Math.min(count-n,pattern.length-offset);pattern.copy(buffer,n,offset,offset+take);n+=take;}
  if(position<video.length)video.copy(buffer,0,position,Math.min(video.length,position+count));
  const boxStart=Math.max(position,video.length),boxEnd=Math.min(position+count,video.length+freeBox.length);
  if(boxStart<boxEnd)freeBox.copy(buffer,boxStart-position,boxStart-video.length,boxEnd-video.length);
  return buffer;
}
function bencode(value) {
  if(Buffer.isBuffer(value))return Buffer.concat([Buffer.from(`${value.length}:`),value]);
  if(typeof value==='string')return bencode(Buffer.from(value));
  if(typeof value==='number')return Buffer.from(`i${value}e`);
  if(Array.isArray(value))return Buffer.concat([Buffer.from('l'),...value.map(bencode),Buffer.from('e')]);
  return Buffer.concat([Buffer.from('d'),...Object.keys(value).sort().flatMap(key=>[bencode(key),bencode(value[key])]),Buffer.from('e')]);
}
const tailHash=createHash('sha1').update(pattern).digest();
const hashes=Array.from({length:total/pieceLength},(_,index)=>index*pieceLength>=video.length+freeBox.length?tailHash:createHash('sha1').update(dataAt(index*pieceLength,pieceLength)).digest());
const torrent=bencode({'url-list':[`http://${host}:${port}/video.mp4`],info:{length:total,name:'Yoink-streaming-test.mp4','piece length':pieceLength,pieces:Buffer.concat(hashes)}});
const clipPieces=[];for(let i=0;i<video.length;i+=pieceLength)clipPieces.push(createHash('sha1').update(video.subarray(i,Math.min(i+pieceLength,video.length))).digest());
const clipTorrent=bencode({'url-list':[`http://${host}:${port}/clip.mp4`],info:{length:video.length,name:'Phone-download-test.mp4','piece length':pieceLength,pieces:Buffer.concat(clipPieces)}});
http.createServer((request,response)=>{
  if(request.url==='/clip.torrent'){response.writeHead(200,{'Content-Type':'application/x-bittorrent'});response.end(clipTorrent);return;}
  if(request.url==='/fixture.torrent'){response.writeHead(200,{'Content-Type':'application/x-bittorrent'});response.end(torrent);return;}
  if(!['/video.mp4','/clip.mp4'].includes(request.url)){response.writeHead(404).end();return;}
  const size=request.url==='/clip.mp4'?video.length:total;
  let start=0,end=size-1;const range=request.headers.range;
  if(range){const match=/^bytes=(\d+)-(\d*)$/.exec(range);if(!match){response.writeHead(416).end();return;}start=Number(match[1]);end=match[2]?Math.min(Number(match[2]),end):end;}
  if(start>end||start>=size){response.writeHead(416).end();return;}
  response.writeHead(range?206:200,{'Content-Type':'video/mp4','Accept-Ranges':'bytes','Content-Length':end-start+1,...(range?{'Content-Range':`bytes ${start}-${end}/${size}`}:{})});
  if(request.method==='HEAD'){response.end();return;}
  console.log('Test range',start,end);
  const stream=Readable.from((async function*(){for(let position=start;position<=end;){const count=Math.min(65536,end-position+1);yield dataAt(position,count);position+=count;await new Promise(resolve=>setTimeout(resolve,1));}})());
  stream.pipe(response);response.on('close',()=>stream.destroy());
}).listen(port,'0.0.0.0',()=>console.log(`8 GiB fixture ready: http://${host}:${port}/fixture.torrent`));
