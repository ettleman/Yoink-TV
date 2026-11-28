// Generated MPEG-TS fixtures only. The sequence jump reproduces a public-feed VLC abort.
import http from 'node:http';
import fs from 'node:fs/promises';
import path from 'node:path';
const root=process.argv[2];if(!root)throw Error('Pass the generated HLS fixture directory');
const segments=(await fs.readdir(root)).filter(n=>/^segment\d+\.ts$/.test(n)).sort((a,b)=>Number(a.match(/\d+/)[0])-Number(b.match(/\d+/)[0]));
if(!segments.length)throw Error('Generate a short H.264/AAC HLS fixture first');
let began=Date.now(),reads=0;
const server=http.createServer(async(req,res)=>{
 try{
  const name=req.url.slice(1);
  if(name==='master.m3u8'){res.setHeader('Content-Type','application/vnd.apple.mpegurl');res.end('#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=3000000\nmedia.m3u8\n');return;}
  if(name==='media.m3u8'){
   if(!reads++)began=Date.now();const slot=Math.floor((Date.now()-began)/3000),seq=1000+slot+(slot>=3?100:0);
   res.setHeader('Content-Type','application/vnd.apple.mpegurl');res.setHeader('Cache-Control','no-store');
   res.end('#EXTM3U\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:'+seq+'\n'+Array.from({length:4},(_,i)=>'#EXTINF:3,\n'+segments[(slot+i)%segments.length]).join('\n')+'\n');return;
  }
  if(segments.includes(name)){res.setHeader('Content-Type','video/mp2t');res.end(await fs.readFile(path.join(root,name)));return;}
  res.writeHead(404).end();
 }catch{res.writeHead(500).end();}
});
server.listen(Number(process.env.PORT||8897),'0.0.0.0',()=>console.log('Generated HLS fixture on port',server.address().port));
