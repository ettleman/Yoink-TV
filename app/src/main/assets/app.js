'use strict';
const $ = s => document.querySelector(s);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const icons = {
  sports:'<circle cx="12" cy="12" r="9"/><path d="m12 7 4.8 3.5-1.8 5.7H9L7.2 10.5ZM12 3v4m8.5 2.2-3.7 1.3m.5 8.8L15 16.2M6.7 19.3 9 16.2M3.5 9.2l3.7 1.3"/>',
  home:'<path d="m3 10 9-7 9 7v11h-6v-7H9v7H3Z"/>',
  explore:'<circle cx="12" cy="12" r="9"/><path d="m16 8-2.5 5.5L8 16l2.5-5.5Z"/>',
  library:'<path d="M6 3h12v19l-6-4-6 4Z"/>',
  phone:'<rect x="6" y="2" width="12" height="20" rx="3"/><path d="M11 18h2"/>',
  play:'<path d="m8 4 12 8-12 8Z"/>',
  search:'<circle cx="10.5" cy="10.5" r="7"/><path d="m16 16 5 5"/>',
  settings:'<path d="M4 6h16M4 12h16M4 18h16"/><circle cx="8" cy="6" r="2" fill="#222936"/><circle cx="16" cy="12" r="2" fill="#222936"/><circle cx="9" cy="18" r="2" fill="#222936"/>',
  more:'<circle cx="4" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="20" cy="12" r="1"/>',
  next:'<path d="m9 5 7 7-7 7"/>',
  back:'<path d="m10 5-7 7 7 7M3 12h18"/>',
  close:'<path d="m5 5 14 14M19 5 5 19"/>',
  check:'<path d="m5 12 5 5L20 6"/>',
  clock:'<circle cx="12" cy="12" r="9"/><path d="M12 6v6l4 2"/>',
  spark:'<path d="m12 2 3 7 7 3-7 3-3 7-3-7-7-3 7-3Z"/>',
  link:'<path d="m10 7 3-3a5 5 0 0 1 7 7l-4 4M14 17l-3 3a5 5 0 0 1-7-7l4-4m0 8 8-8"/>',
  download:'<path d="M12 3v12m-6-6 6 6 6-6M4 16v5h16v-5"/>',
  rotate:'<path d="M19 7a8 8 0 1 1-7-3m0-3 4 3-4 4"/>',
  cast:'<rect x="3" y="3" width="18" height="14" rx="2"/><path d="M3 14a7 7 0 0 1 7 7M3 18a3 3 0 0 1 3 3M3 21h.01"/>',
  tv:'<rect x="3" y="5" width="18" height="13" rx="2"/><path d="M8 22h8m-4-4v4"/>'
};
const icon = name => `<svg viewBox="0 0 24 24" aria-hidden="true">${icons[name] || icons.play}</svg>`;
const logo = '<svg viewBox="0 0 72 72" aria-hidden="true"><circle cx="29" cy="24" r="21" fill="#4776f5"/><circle cx="47" cy="38" r="21" fill="#ef557f" fill-opacity=".87"/><circle cx="27" cy="48" r="21" fill="#40d99a" fill-opacity=".85"/><path d="M10 33a21 21 0 0 1 34-10 21 21 0 0 1 2 22A21 21 0 0 1 10 33" fill="#b7e5dd" fill-opacity=".3"/></svg>';
const pending = new Map(), actions = new Map(); let counter = 0;
const isRemote = document.body.classList.contains('phone-remote');
let remoteKey = '';
if (isRemote) {
  try {
    remoteKey = location.hash.slice(1) || localStorage.getItem('yoink-remote-key') || '';
    if (location.hash) { localStorage.setItem('yoink-remote-key', remoteKey); history.replaceState(null, '', location.pathname); }
  } catch (_) { remoteKey = location.hash.slice(1); }
}
const api = (method, args = {}) => {
  if (isRemote) return remoteRequest(method, args);
  return new Promise((resolve, reject) => {
    const id = `r${++counter}`; pending.set(id, {resolve, reject});
    if (!window.Yoink) { pending.delete(id); reject(Error('Open this interface in the Yoink TV app.')); return; }
    window.Yoink.request(id, method, JSON.stringify(args));
  });
};
async function remoteRequest(method, args) {
  if (!remoteKey) throw Error('Scan the QR code in Yoink on your TV to connect.');
  const controller = new AbortController(); const timeout = setTimeout(() => controller.abort(), method === 'playJob' ? 150000 : ['sportsPlay','sportsRefresh'].includes(method) ? 90000 : 45000);
  try {
    const compact = {...args}; if (compact.meta) { compact.meta = {...compact.meta}; delete compact.meta.videos; }
    const response = await fetch('/api', {method:'POST', headers:{'Content-Type':'application/json','X-Yoink-Key':remoteKey}, body:JSON.stringify({method,args:compact}), signal:controller.signal});
    const data = await response.json(); if (!response.ok || data.error) throw Error(data.error || 'The TV could not complete this action.');
    return data.result;
  } catch (error) {
    if (error.name === 'AbortError' || error instanceof TypeError) throw Error('TV disconnected. Keep Yoink open and both devices on the same Wi-Fi, then try again.');
    throw error;
  } finally { clearTimeout(timeout); }
}
window.resolveNative = (id, result, error) => { const task = pending.get(id); if (!task) return; pending.delete(id); error ? task.reject(Error(error)) : task.resolve(result); };
function action(fn) { const id = `a${++counter}`; actions.set(id, fn); return id; }
function button(text, fn, cls = '', symbol = '') { if(isRemote&&text==='Play')text='Play on TV'; return `<button class="${esc(cls)}" data-focus="${esc(symbol+':'+text)}" data-do="${action(fn)}">${symbol ? icon(symbol) : ''}${esc(text)}</button>`; }
function img(url, cls = '', alt = '') { return /^https:\/\//i.test(url || '') ? `<img src="${esc(url)}" class="${esc(cls)}" alt="${esc(alt)}" loading="lazy">` : ''; }
const genres = ['Action','Adventure','Animation','Biography','Comedy','Crime','Documentary','Drama','Family','Fantasy','History','Horror','Mystery','Romance','Sci-Fi','Sport','Thriller','War','Western'];
let state = {favorites:{}, episodeSaves:{}, seen:{}, progress:{}, transfers:[], settings:{}, playlists:[], carousels:[]};
let page = 'home', meta = null, selectedSeason = 1, browseType = 'movie', browseQuery = '', libraryType = 'all', libraryView = 'all', browseFilter = {genre:'',year:0,order:''};
let focusedBeforeOverlay = null, renderVersion = 0, drawerContext = null, preparing = null, playerMode = 'closed', sourceVersion = 0;
let toastTimer, detailReturn = 'explore';
let homeQrLoading=false, homeQrCheckedAt=0;
function toast(message) { $('#toast').textContent = message; $('#toast').hidden = false; clearTimeout(toastTimer); toastTimer = setTimeout(() => $('#toast').hidden = true, 6500); }
async function guard(fn) { try { return await fn(); } catch (error) { if(isRemote&&/disconnected|scan the qr/i.test(error.message))$('#connection').textContent='Disconnected · Keep Yoink open on your TV'; toast(error.message); } }
document.addEventListener('click', event => {
  const target = event.target.closest('[data-do]'); if (target && !target.disabled) guard(() => actions.get(target.dataset.do)?.(event));
});
document.addEventListener('error', event => { if (event.target.tagName === 'IMG') event.target.hidden = true; }, true);
const main = $('#main');
function loading(message = 'Loading…') { return `<div class="loading"><span class="loader"></span>${esc(message)}</div>`; }
function empty(title, text, label, fn, symbol = 'library') { return `<div class="empty">${icon(symbol)}<h2>${esc(title)}</h2><p class="muted small">${esc(text)}</p>${label ? button(label, fn, 'primary') : ''}</div>`; }
function formatBytes(bytes) { if (!(bytes > 0)) return '—'; const i = Math.min(3, Math.floor(Math.log(bytes) / Math.log(1024))); return `${(bytes / 1024 ** i).toFixed(i > 1 ? 1 : 0)} ${['B','KB','MB','GB'][i]}`; }
function time(ms) { const s = Math.floor(Math.max(0, ms) / 1000); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2,'0')}`; }
function eta(seconds) { return seconds < 0 || !Number.isFinite(seconds) ? 'Estimating time remaining' : seconds < 60 ? 'Less than a minute left' : `${Math.ceil(seconds / 60)} min left`; }
function epKey(m, video) { return `${m.id}:${video?.season || 0}:${video?.episode || 0}`; }
function released(video) { return !video.released || new Date(video.released).getTime() <= Date.now(); }
function countdown(video) { const days = Math.ceil((new Date(video.released).getTime() - Date.now()) / 86400000); return days > 0 ? `Available in ${days} ${days === 1 ? 'day' : 'days'}` : 'Release date to be announced'; }
function episodeLabel(video) { return video ? `S${String(video.season).padStart(2,'0')} E${String(video.episode).padStart(2,'0')}` : ''; }
function progressBar(fraction) { return `<div class="progress"><i style-placeholder="${fraction}"></i></div>`; }
// Progress uses DOM style properties so the content security policy needs no inline CSS.
function updateBars(scope = document) { scope.querySelectorAll('[style-placeholder]').forEach(el => { el.style.width = `${Math.max(0, Math.min(1, Number(el.getAttribute('style-placeholder')) || 0)) * 100}%`; }); }
function normalize(m) { return {...m, name:m.name || m.title || 'Untitled', type:m.type === 'series' ? 'series' : 'movie'}; }
function poster(item, landscape = false, record = null) {
  const m = normalize(item); const seen = !!state.seen[epKey(m)];
  return `<button class="poster ${landscape ? 'landscape' : ''}" data-key="title-${esc(m.id)}" data-do="${action(() => record ? resumeRecord(record) : showDetail(m))}"><span class="fallback">${esc(m.name)}</span>${img(landscape ? (m.background || m.poster) : m.poster)}<span class="caption"><strong>${esc(m.name)}</strong><span>${esc(record ? `${episodeLabel(record)}${record.episode ? ' · ' : ''}${Math.round(record.fraction * 100)}% watched` : `${m.releaseInfo || ''}${m.type === 'series' ? ' · TV series' : ''}`)}</span>${record ? progressBar(record.fraction) : ''}</span>${seen ? `<span class="seen">${icon('check')}</span>` : ''}</button>`;
}
function focusables(scope) { return [...scope.querySelectorAll('button:not(:disabled),input,select,[tabindex="0"]')].filter(el => !el.closest('[hidden]') && el.getBoundingClientRect().width > 0); }
const focusMemory = new Map();
let playbackReturnFocus = '';
function focusKey(el) { return el?.dataset?.key ? `key:${el.dataset.key}` : el?.id ? `id:${el.id}` : el?.dataset?.tab ? `tab:${el.dataset.tab}` : el?.dataset?.focus ? `action:${el.dataset.focus}` : ''; }
function focusRoute() { return page==='detail'?`detail:${meta?.id}:${selectedSeason}`:page==='explore'?`explore:${browseType}:${browseQuery}:${JSON.stringify(browseFilter)}`:page==='library'?`library:${libraryType}:${libraryView}`:page; }
function findFocus(key, scope = document) { return focusables(scope).find(el=>focusKey(el)===key); }
function focusElement(el) {
  if(isRemote || !el || el.disabled || !el.isConnected || el.closest('[hidden]'))return false;
  el.focus({preventScroll:true}); el.scrollIntoView({block:'nearest',inline:'nearest',behavior:'auto'});
  if(page==='sports'||page==='home'&&(el.closest('header')||el.closest('.home-hero')))main.scrollTop=0;
  return true;
}
function rememberFocus() {
  if(isRemote || !main.dataset.focusRoute)return;
  const previous=focusMemory.get(main.dataset.focusRoute)||{};
  focusMemory.set(main.dataset.focusRoute,{key:main.contains(document.activeElement)?focusKey(document.activeElement):previous.key,scroll:main.scrollTop,strips:[...main.querySelectorAll('.rail,.chips')].map(el=>el.scrollLeft)});
}
function focusFirst(scope = main) {
  if(isRemote)return;
  requestAnimationFrame(()=>{
    const preferred=scope.querySelector('[data-initial-focus]')||scope.querySelector('.menu-item.active')||scope.querySelector('.source .primary')||scope.querySelector('.sports-channel .primary')||scope.querySelector('input,select')||scope.querySelector('.primary');
    focusElement(preferred&&!preferred.disabled?preferred:focusables(scope)[0]);
  });
}
function defaultPageFocus() {
  if(page==='detail')return main.querySelector('[data-key="detail-play"]')||main.querySelector('.resume-banner .primary')||main.querySelector('.episode-play[data-next]:not(:disabled)')||main.querySelector('.episode-play:not(:disabled)')||main.querySelector('#seasonTabs .active');
  if(page==='home')return main.querySelector('.rail .poster')||main.querySelector('#homeSearch');
  if(page==='sports')return main.querySelector('.sports-watch:not(:disabled)')||main.querySelector('.empty button')||main.querySelector('#sports-upcoming')||main.querySelector('#sportsTeam');
  if(page==='explore'||page==='library')return main.querySelector('.grid .poster')||main.querySelector('.channel')||main.querySelector('input[type=search]');
  return null;
}
function focusPage(options={}) {
  if(isRemote)return;
  const version=renderVersion;
  requestAnimationFrame(()=>{
    if(version!==renderVersion)return;
    if(page==='home'&&document.activeElement.id==='homeRemoteQr')return;
    if(!$('#modal').hidden||!$('#drawer').hidden)return;
    const saved=options.restore?focusMemory.get(focusRoute()):null;
    if(saved){[...main.querySelectorAll('.rail,.chips')].forEach((el,i)=>el.scrollLeft=saved.strips?.[i]||0);main.scrollTop=saved.scroll||0;}
    const target=findFocus(options.focus,main)||findFocus(saved?.key,main)||defaultPageFocus()||focusables(main)[0];
    focusElement(target);if(page==='home'&&!saved&&!options.focus)main.scrollTop=0;rememberFocus();
  });
}
function restoreOverlayFocus() { if(isRemote)return; if(!focusElement(focusedBeforeOverlay))focusPage({focus:focusKey(focusedBeforeOverlay),restore:true}); }
function renderDone(focus=true,options={}) { updateBars(); main.dataset.focusRoute=focusRoute(); if(focus)focusPage(options); }
document.addEventListener('focusin',e=>{if(main.contains(e.target)&&$('#modal').hidden&&$('#drawer').hidden)rememberFocus();});
async function refreshHomeQr() {
  const qr=$('#homeRemoteQr');
  if(isRemote||!qr||page!=='home'||homeQrLoading||Date.now()-homeQrCheckedAt<30000)return;
  homeQrLoading=true;homeQrCheckedAt=Date.now();
  try {
    const info=await api('phoneRemoteQr');
    if(!info.image?.startsWith('data:image/png;base64,'))throw Error('QR unavailable');
    const image=$('#homeRemoteQrImage');if(image.getAttribute('src')!==info.image)image.src=info.image;
    image.hidden=false;$('#homeRemoteQrPlaceholder').hidden=true;
    $('#homeRemoteQrHint').textContent='Scan with your phone · Same Wi-Fi';
  } catch (_) { $('#homeRemoteQrHint').textContent='Connect your TV to Wi-Fi to pair'; }
  finally {homeQrLoading=false;}
}
function headerState() {
  const qr=$('#homeRemoteQr');if(qr){qr.hidden=page!=='home';if(!qr.hidden)refreshHomeQr();}
  if(isRemote)$('#connection').textContent=state.tvActive===false?'Open Yoink on your TV to play':'Connected to your TV';
  document.querySelectorAll('[data-tab]').forEach(el => { el.classList.toggle('active', el.dataset.tab === page || (page === 'detail' && el.dataset.tab === detailReturn)); el.setAttribute('aria-current', el.classList.contains('active') ? 'page' : 'false'); });
  $('#nowPlaying').hidden = playerMode === 'closed';
}
for (const tab of ['home','explore','sports','library']) { const el = $(`[data-tab="${tab}"]`); el.innerHTML = icon(tab) + '<span>'+tab[0].toUpperCase()+tab.slice(1)+'</span>'; el.onclick = () => guard(() => navigate(tab)); }
if($('#homeRemoteQr')){const qr=$('#homeRemoteQr');$('#homeRemoteQrPlaceholder').innerHTML=icon('phone');qr.onclick=()=>guard(()=>api('phoneRemote'));qr.onfocus=()=>{qr.setAttribute('aria-expanded','true');if(page==='home')main.scrollTop=0;};qr.onblur=()=>qr.setAttribute('aria-expanded','false');}
$('#phoneButton').innerHTML = icon('phone'); $('#phoneButton').onclick = () => guard(() => api('phoneRemote'));
$('#settingsButton').innerHTML = icon('settings'); $('#settingsButton').onclick = () => guard(() => navigate('settings'));
$('#nowPlaying').innerHTML = icon('play'); $('#nowPlaying').onclick = () => guard(() => api('maximize'));
if (isRemote) { $('#phoneButton').innerHTML=icon('cast'); $('#phoneButton').title='Cast from this device'; $('#phoneButton').onclick=()=>guard(castMenu); $('#settingsButton').innerHTML=icon('download'); $('#settingsButton').title='Downloads to this device'; $('#settingsButton').onclick=()=>guard(downloadsMenu); }
async function sync() { state = await api('state'); headerState(); if (isRemote) { await updateRemotePlayer(); renderPhoneDownloads(); } }
async function navigate(next, options = {}) {
  rememberFocus(); sourceVersion++; closeOverlays(); page = next; main.classList.toggle('sports-page',next==='sports');document.body.classList.toggle('sports-open',next==='sports');renderVersion++; main.scrollTop = 0; headerState();
  if (actions.size > 15000) actions.clear();
  const v = renderVersion; main.innerHTML = loading();
  try {
    await sync();
    if (v !== renderVersion) return;
    switch (next) {
      case 'home': await home(v); break;
      case 'explore': await explore(v); break;
      case 'library': library(); break;
      case 'sports': await sports(v); break;
      case 'buffer': bufferPage(); break;
      case 'settings': settings(); break;
      case 'detail': await detail(v); break;
    }
    if (v === renderVersion) renderDone(!options.keepFocus,options);
  } catch (e) { if (v === renderVersion) { main.innerHTML = `<div class="error">${esc(e.message)}</div>` + button('Try again', () => navigate(next), '', 'back'); renderDone(); } }
}
function searchField(id, placeholder, initial = '') { return `<div class="field">${icon('search')}<input id="${id}" type="search" placeholder="${esc(placeholder)}" value="${esc(initial)}" autocomplete="off" spellcheck="false" aria-label="${esc(placeholder)}">${button('Search', () => searchInput(id), '', 'search')}</div>`; }
async function searchInput(id) {
  const value = $(`#${id}`).value.trim();
  if(id==='librarySearch'){focusElement(main.querySelector('.poster:not([hidden]),.channel:not([hidden])'));return;}
  if (!value) return;
  if (/^magnet:\?|^https?:\/\//i.test(value)) return linkFlow(value);
  browseQuery = value; await navigate('explore');
}
document.addEventListener('keydown', event => {
  if (event.key === 'Enter' && event.target.matches('input[type=search]')) { event.preventDefault(); guard(() => searchInput(event.target.id)); }
});
async function home(version) {
  const watching = Object.values(state.progress).filter(p => p.meta?.id && p.fraction > .01 && p.fraction < .97).sort((a,b) => b.updated - a.updated);
  main.innerHTML = `<section class="home-hero"><div class="brand">${logo}<span>Yoink</span></div><p class="muted">Watch anything.</p>${searchField('homeSearch','Paste a link, or find a film or TV show…')}<div class="actions">${button("Can't pick a film?", () => spin(), '', 'spark')}${button('Spin the wheel', () => spin(), 'rainbow')}</div></section>`;
  if (watching.length) main.insertAdjacentHTML('beforeend', `<div class="section-head"><h2>Continue watching</h2>${button('View all', () => {libraryView='watch';navigate('library');},'soft')}</div><div class="rail">${watching.slice(0,8).map(p => poster(p.meta,true,p)).join('')}</div>`);
  else main.insertAdjacentHTML('beforeend', `<div class="section-head"><h2>Make yourself at home</h2><span class="muted small">Everything runs on this TV</span></div><div class="actions">${button('Discover something new', () => navigate('explore'), '', 'explore')}${button('Open a link', () => openLink(), '', 'link')}${isRemote?'':button('Add live TV', () => addPlaylist(), '', 'tv')}</div>`);
  const result = await api('browse', {type:'movie'}).catch(() => ({items:[]}));
  if (version !== renderVersion) return;
  if (result.items.length) main.insertAdjacentHTML('beforeend', `<div class="section-head"><h2>Popular tonight</h2>${button('Explore',()=>{browseQuery='';navigate('explore');},'soft')}</div><div class="rail">${result.items.slice(0,14).map(m=>poster(m)).join('')}</div>`);
  for (const collection of state.carousels || []) {
    try {
      const items = (await api('browse',{type:collection.type||'movie',genre:collection.genre||'',year:collection.year||0,order:collection.order||''})).items;
      if (version !== renderVersion) return;
      main.insertAdjacentHTML('beforeend', `<div class="section-head"><h2>${esc(collection.name)}</h2>${isRemote?'':button('Remove',()=>removeCollection(collection.id),'soft')}</div><div class="rail">${items.slice(0,14).map(m=>poster(m)).join('')}</div>`);
    } catch (_) { /* A failing collection leaves the rest of Home available. */ }
  }
  main.insertAdjacentHTML('beforeend', `<div class="section-head"><span class="muted small">Your own corner of cinema.</span>${isRemote?'':button('Add collection',()=>addCollection(),'soft','library')}</div>`);
}
async function explore(version) {
  main.innerHTML = `<div class="section-head"><div><h1>Explore</h1><p class="muted small">Find your next favourite film or series.</p></div>${button('Open a link',()=>openLink(),'','link')}</div>${searchField('exploreSearch','Titles, directors, actors…',browseQuery)}<div class="section-head"><div class="chips">${button('Movies',()=>{browseType='movie';navigate('explore');},browseType==='movie'?'active':'')}${button('TV series',()=>{browseType='series';navigate('explore');},browseType==='series'?'active':'')}${button(browseFilter.genre||'All genres',()=>genrePicker())}${button(browseFilter.year||'Any year',()=>yearPicker())}${button(({rating:'IMDb rating',newest:'Newest',title:'A–Z'})[browseFilter.order]||'Popular',()=>orderPicker())}${browseQuery?button('Clear search',()=>{browseQuery='';navigate('explore');},'soft','close'):''}</div></div><div id="catalogResults">${loading()}</div>`;
  const result = await api(browseQuery?'search':'browse',{...browseFilter,type:browseType,query:browseQuery});
  if (version !== renderVersion) return;
  const items = result.items.filter(m => !browseQuery || m.type===browseType).filter(m => !browseFilter.genre || !m.genres || m.genres.includes(browseFilter.genre));
  $('#catalogResults').innerHTML = items.length ? `<div class="grid">${items.map(m=>poster(m)).join('')}</div>${button('Load more',()=>moreCatalog(items.length),'soft')}` : empty('No titles found','Try another title or clear the filters.');
}
async function moreCatalog(skip) {
  if (browseQuery) return toast('Try a more specific search to find more titles.');
  const version = renderVersion; const result = await api('browse',{...browseFilter,type:browseType,skip});
  if (version !== renderVersion) return;
  const grid = $('#catalogResults .grid'); const ids = new Set([...grid.querySelectorAll('[data-key]')].map(e=>e.dataset.key));
  const items = result.items.filter(m => !ids.has(`title-${m.id}`));
  if (!items.length) return toast('You’ve reached the end of these results.');
  grid.insertAdjacentHTML('beforeend',items.map(m=>poster(m)).join(''));
  const endButton = $('#catalogResults>button'); const replacement = document.createElement('div'); replacement.innerHTML=button('Load more',()=>moreCatalog(skip+result.items.length),'soft'); endButton.replaceWith(replacement.firstChild);if(!isRemote)focusElement([...grid.querySelectorAll('.poster')].find(el=>el.dataset.key===`title-${items[0].id}`));
}
function chooser(title, options, selected, onPick) { showModal(`<h2>${esc(title)}</h2>${options.map(([value,label])=>button(label,()=>{closeModal();return onPick(value);},`menu-item ${value===selected?'active':''}`)).join('')}${button('Close',closeModal,'soft')}`); }
function genrePicker() { chooser('Genre',[['','All genres'],...genres.map(g=>[g,g])],browseFilter.genre,value=>{browseFilter.genre=value;navigate('explore');}); }
function orderPicker() { chooser('Sort by',[['','Popular'],['rating','IMDb rating'],['newest','Newest first'],['title','Title A–Z']],browseFilter.order,value=>{browseFilter.order=value;navigate('explore');}); }
function yearPicker() { const year=new Date().getFullYear(); chooser('Year',[[0,'Any year'],...Array.from({length:70},(_,i)=>[year-i,String(year-i)])],browseFilter.year,value=>{browseFilter.year=value;navigate('explore');}); }
async function showDetail(item) { detailReturn = ['home','library'].includes(page)?page:'explore'; meta=normalize(item); selectedSeason=0; await navigate('detail'); }
async function detail(version) {
  const full = normalize(await api('detail',{id:meta.id,type:meta.type}).catch(error=>{if(meta.description)return meta;throw error;})); if (version !== renderVersion) return; meta=full;
  const videos = (full.videos||[]).filter(v=>v.season>0&&v.episode>0).sort((a,b)=>a.season-b.season||a.episode-b.episode);
  const records = Object.values(state.progress).filter(p=>p.meta?.id===full.id&&p.fraction<.97&&p.fraction>.01).sort((a,b)=>b.updated-a.updated);
  const resume = records[0]; const seasons=[...new Set(videos.map(v=>v.season))];
  if (!seasons.includes(selectedSeason)) selectedSeason = resume?.season || videos.find(v=>released(v)&&!state.seen[epKey(full,v)]&&(state.progress[epKey(full,v)]?.fraction||0)<.97)?.season || seasons[0] || 1;
  main.innerHTML = `<section class="detail">${img(full.background,'detail-art')}<button class="back" data-do="${action(()=>navigate(detailReturn,{restore:true}))}">${icon('back')}Back to ${detailReturn==='home'?'Home':detailReturn==='library'?'Library':'browse'}</button><div class="detail-content">${img(full.poster,'detail-poster')}<div class="detail-copy"><span class="eyebrow">${full.type==='series'?'TV series':'Movie'}</span><h1>${esc(full.name)}</h1><div class="metadata"><span>${esc(full.releaseInfo||'')}</span>${full.imdbRating?`<span class="warning">★ IMDb ${esc(full.imdbRating)}</span>`:''}<span>${esc((full.genres||[]).join(' · '))}</span><span>${esc(full.runtime||'')}</span></div><p class="description">${esc(full.description||'')}</p><div class="actions">${full.type==='movie'?button(resume?'Continue watching':'Play',()=>playTitle(full), 'primary','play'):''}${button(state.favorites[full.id]?'Saved':'Save to library',()=>favorite(full),state.favorites[full.id]?'active':'','library')}${button(state.seen[epKey(full)]?'Seen':'Mark seen',()=>markSeen(full,null),'','check')}${isRemote&&full.type==='movie'?button('Download to this device',()=>downloadTitle(full), '', 'download'):''}${full.type==='movie'?button('View sources',()=>openSources(full),'','more'):''}</div></div></div></section>`;
  const primary=main.querySelector('.detail .primary');if(primary)primary.dataset.key='detail-play';
  const detailButtons=main.querySelectorAll('.detail .actions button');detailButtons.forEach((el,i)=>{if(el!==primary)el.dataset.key=`detail-action-${i}`;});
  if (full.type==='series') {
    main.insertAdjacentHTML('beforeend',`<section><div class="episodes-heading"><h2>Episodes</h2><span class="muted small">${seasons.length} seasons · ${videos.length} episodes</span></div>${resume?`<div class="resume-banner"><div><strong>Continue ${episodeLabel(resume)}</strong><p>${time(resume.time)} of ${time(resume.length)} · ${Math.round(resume.fraction*100)}% watched</p>${progressBar(resume.fraction)}</div>${button('Continue',()=>resumeRecord(resume),'primary','play')}</div>`:''}<div class="chips" id="seasonTabs">${seasons.map(s=>button(`Season ${s}`,()=>changeSeason(s),s===selectedSeason?'active':'')).join('')}</div><div id="episodes"></div></section>`);
    if (!videos.length) $('#episodes').innerHTML=empty('Episodes are not available yet','Check back closer to the release date.'); else episodeGrid();
  } else {
    const credits = [...(full.director||[]).map(n=>['Director',n]),...(full.cast||[]).slice(0,8).map(n=>['Cast',n])];
    main.insertAdjacentHTML('beforeend', `<div class="section-head"><h2>About the film</h2></div><p class="muted small">${esc(full.description||'No synopsis is available.')}</p>${credits.length?`<div class="section-head"><h2>Cast & crew</h2></div><div class="chips">${credits.map(([role,name])=>button(`${name} · ${role}`,()=>{browseQuery=name;navigate('explore');})).join('')}</div>`:''}<div class="section-head"><span class="muted small">Play automatically picks the strongest available source.</span></div>`);
  }
}
function changeSeason(season) { rememberFocus();selectedSeason=season; $('#seasonTabs').innerHTML=[...new Set((meta.videos||[]).filter(v=>v.season>0).map(v=>v.season))].sort((a,b)=>a-b).map(s=>button(`Season ${s}`,()=>changeSeason(s),s===season?'active':'')).join(''); episodeGrid(); renderDone(); }
function episodeGrid() {
  const videos=(meta.videos||[]).filter(v=>v.season===selectedSeason&&v.episode>0).sort((a,b)=>a.episode-b.episode);
  $('#episodes').innerHTML = `<div class="episode-grid">${videos.map(v=>{
    const key=epKey(meta,v), progress=state.progress[key], seen=state.seen[key]||progress?.fraction>=.97, upcoming=!released(v), saved=state.episodeSaves?.[key];
    return `<article class="episode ${progress&&progress.fraction<.97?'current':''}"><button class="episode-play" ${upcoming?'disabled':''} data-do="${action(()=>playTitle(meta,v))}" data-key="ep-${key}"><div class="episode-image">${img(v.thumbnail||meta.background)}<span class="episode-number">${episodeLabel(v)}</span>${!upcoming?`<span class="play-circle">${icon(seen?'check':'play')}</span>`:''}</div><div class="episode-body"><h3>${esc(v.title||`Episode ${v.episode}`)}</h3><p>${esc(upcoming?countdown(v):(v.overview||v.description||v.released?.slice(0,10)||''))}</p>${progress?progressBar(progress.fraction):''}</div></button><div class="episode-footer"><span class="${upcoming?'warning':''}">${esc(upcoming?countdown(v):seen?'Watched':progress?`${Math.round(progress.fraction*100)}% watched`:saved?'Saved':v.runtime||'Ready to play')}</span><button title="Episode options" aria-label="Options for episode ${v.episode}" data-key="options-${key}" data-do="${action(()=>episodeMenu(meta,v))}">${icon('more')}</button></div></article>`;
  }).join('')}</div>`;
  const next=videos.find(v=>released(v)&&!state.seen[epKey(meta,v)]&&(state.progress[epKey(meta,v)]?.fraction||0)<.97);
  const key=next?`ep-${epKey(meta,next)}`:'';$('#episodes').querySelectorAll('.episode-play').forEach(el=>{if(el.dataset.key===key)el.dataset.next='true';});
}
async function favorite(m) { const key=focusKey(document.activeElement);state=await api('favorite',{meta:m,saved:!state.favorites[m.id]}); await navigate('detail',{focus:key,restore:true}); }
async function markSeen(m,v) { const from=focusKey(document.activeElement);const key=epKey(m,v); state=await api('seen',{key,seen:!state.seen[key]}); if (page==='detail') await navigate('detail',{focus:from,restore:true}); }
function episodeMenu(m,v) {
  const key=epKey(m,v);
  showModal(`<span class="eyebrow">${episodeLabel(v)}</span><h2>${esc(v.title||m.name)}</h2>${released(v)?button('Play',()=>{closeModal();playTitle(m,v);},'menu-item','play'):`<p class="warning">${esc(countdown(v))}</p>`}${isRemote&&released(v)?button('Download to this device',()=>downloadTitle(m,v),'menu-item','download'):''}${button('View sources',()=>{closeModal();openSources(m,v);},'menu-item','more')}${button(state.episodeSaves?.[key]?'Unsave episode':'Save episode',async()=>{state=await api('episodeFavorite',{meta:m,episode:v,saved:!state.episodeSaves?.[key]});closeModal();if(page==='detail'){episodeGrid();updateBars();focusPage({focus:`key:options-${key}`});}},'menu-item','library')}${button(state.seen[key]?'Mark unwatched':'Mark watched',()=>{closeModal();markSeen(m,v);},'menu-item','check')}${button('Close',closeModal,'soft')}`);
}
function playInfo(m,v) { const {videos,...brief}=m; return {meta:brief,name:`${m.name}${v?` · ${episodeLabel(v)} · ${v.title||''}`:''}`,season:v?.season||0,episode:v?.episode||0,key:epKey(m,v)}; }
async function playTitle(m,v=null) {
  if(!isRemote)playbackReturnFocus=page==='detail'&&meta?.id===m.id?(v?`key:ep-${epKey(m,v)}`:'key:detail-play'):focusKey(main.contains(document.activeElement)?document.activeElement:focusedBeforeOverlay);
  if (v && !released(v)) return toast(countdown(v));
  const token=++sourceVersion;
  showModal(`<h2>${esc(v?.title||m.name)}</h2><p><span class="loader"></span>Finding the strongest available source…</p>${button('Cancel',()=>{sourceVersion++;closeModal();},'soft')}`);
  const result=await api('sources',{meta:m,season:v?.season||0,episode:v?.episode||0});
  if (token!==sourceVersion) return;
  const candidates=result.items.filter(s=>s.seeds>0&&!/\b(cam|hdcam|hdts|telesync|tsrip)\b/i.test(s.name));
  const ceiling=state.settings.quality||1080;
  const candidate=candidates.find(s=>Number(/\b(2160|1080|720|480)p\b/i.exec(s.name)?.[1]||720)<=ceiling)||candidates[0];
  if (!candidate) { closeModal(); return openSources(m,v); }
  await startSource(candidate,m,v,true);
}
async function startSource(source,m,v,automatic=false) {
  closeDrawer();const request=++sourceVersion;
  const info={...playInfo(m,v),autoSource:automatic===true};
  showModal(`<h2>Getting ready to play</h2><p>${esc(info.name)}</p><p><span class="loader"></span>Connecting to the source…</p>${button('Cancel',()=>{sourceVersion++;closeModal();})}`);
  try {
    const job=await api('add',{source,meta:m,season:v?.season||0,episode:v?.episode||0,name:info.name,mode:'stream',automatic:automatic===true});
    if(request!==sourceVersion){await api('cancelPlay',{id:job.id});return;}
    await playJob(job,info);
  } catch (error) { if(request!==sourceVersion)return;showModal(`<h2>Unable to start this source</h2><p>${esc(error.message)}</p><div class="actions">${isRemote&&released(v)?button('Download to this device',()=>downloadTitle(m,v),'menu-item','download'):''}${button('View sources',()=>{closeModal();openSources(m,v);},'primary')}${button('Close',closeModal)}</div>`); }
}
async function playJob(job,info=null) {
  preparing={id:job.id,info:info||{...job,key:epKey(job.meta||{},job),jobId:job.id}};
  if (['paused','failed'].includes(job.state)) await api('resume',{id:job.id});
  if(preparing?.id!==job.id)return;
  preparationUI(job);
  try { await api('playJob',{id:job.id,info:preparing.info}); if (preparing?.id===job.id) {preparing=null;closeModal();} }
  catch(error) { if (preparing?.id===job.id) {preparing=null;showModal(`<h2>Playback couldn’t start</h2><p>${esc(error.message)}</p><div class="actions">${button('Try another source',()=>{closeModal();openSources(job.meta||{},job.episode?job:null);},'primary')}${button('Close',closeModal)}</div>`);} }
}
function preparationUI(job) {
  const message=job.state==='metadata'?'Finding peers and retrieving file details…':job.stalled?'Waiting for peers. You can try another source.':job.state==='complete'?'Opening your video…':'Buffering a small part of the video…';
  const content=`<h2>${esc(preparing?.info?.name||job.name)}</h2><div id="preparingStatus"><p><span class="loader"></span>${esc(message)}</p><p>${formatBytes(job.bufferBytes)} temporarily buffered · ${job.peers||0} peers${job.rate?` · ${formatBytes(job.rate)}/s`:''}</p>${progressBar(job.progress||0)}</div><div class="actions">${button('Cancel',async()=>{const id=preparing?.id;preparing=null;if(id)await api('cancelPlay',{id});closeModal();})}</div>`;
  showModal(content,true);
}
async function resumeRecord(record) {
  const job=state.transfers.find(j=>j.id===record.jobId);
  if (job) return playJob(job,record);
  if (record.meta?.id) { const token=++sourceVersion;const m=normalize(await api('detail',{id:record.meta.id,type:record.meta.type}));if(token!==sourceVersion)return;return playTitle(m,(m.videos||[]).find(v=>v.season===record.season&&v.episode===record.episode)||null); }
  if (record.url) return api('play',record);
}
async function openSources(m,v=null,refresh=false) {
  closeModal(); drawerContext={m,v}; const version=++sourceVersion;
  focusedBeforeOverlay=document.activeElement; $('#drawer').hidden=false; $('#shade').hidden=false;
  $('#drawer').innerHTML=`<div class="drawer-head"><div><h2>Sources</h2><p class="muted small">${esc(m.name)}${v?' · '+episodeLabel(v):''}</p></div>${button('Close',closeDrawer,'icon-button','close')}</div>${loading('Finding available sources…')}`;
  focusFirst($('#drawer'));
  try {
    const result=await api('sources',{meta:m,season:v?.season||0,episode:v?.episode||0,refresh}); if(version!==sourceVersion||$('#drawer').hidden)return;
    $('#drawer').innerHTML=`<div class="drawer-head"><div><h2>Sources</h2><p class="muted small">${esc(m.name)}${v?' · '+episodeLabel(v):''}</p></div>${button('Close',closeDrawer,'icon-button','close')}</div><p class="muted small">Play chooses the strongest source automatically. Choose an alternative here.</p><div class="provider-status">${result.providers.map(p=>`<span title="${esc(p.error||'')}">${esc(p.name)} · ${p.pending?'Still checking':p.error?'Unavailable':p.count}</span>`).join('')}</div>${result.items.length?result.items.map((s,i)=>`<article class="source"><h3>${esc(s.name)}</h3><p>${i===0?'Best match · ':''}${esc(s.provider)} · ${s.seeds||0} seeds · ${esc(s.sizeLabel||formatBytes(s.size))}</p>${s.seeds===0?'<p class="warning">No active seeds reported. Playback may not start.</p>':''}<div class="actions">${button('Play',()=>startSource(s,m,v),'primary','play')}${isRemote?button('Download to this device',()=>downloadTitle(m,v,s),'','download'):''}</div></article>`).join(''):empty('No matching sources','Try again later or change provider addresses in Settings.')}<div class="actions">${button('Refresh',()=>openSources(m,v,true),'soft')}${isRemote?'':button('Provider settings',()=>navigate('settings'),'soft')}</div>`;
    $('#drawer').querySelectorAll('.source').forEach((el,i)=>{const play=el.querySelector('.primary');if(play)play.dataset.key=`source-${i}-play`;});
    focusFirst($('#drawer'));
  } catch(error) { if(version===sourceVersion) {$('#drawer').innerHTML=`<h2>Sources unavailable</h2><p class="error">${esc(error.message)}</p>${button('Try again',()=>openSources(m,v))}${button('Close',closeDrawer)}`;focusFirst($('#drawer'));} }
}
function closeDrawer() { if(typeof sportsDrawer!=='undefined')sportsDrawer=null; if($('#drawer').hidden)return;sourceVersion++;$('#drawer').hidden=true;drawerContext=null;if($('#modal').hidden)$('#shade').hidden=true;restoreOverlayFocus(); }
function showModal(html, preserve=false) { if(!preserve||$('#modal').hidden)focusedBeforeOverlay=document.activeElement;$('#modal').innerHTML=html;$('#modal').hidden=false;$('#shade').hidden=false;updateBars($('#modal'));if(!preserve)focusFirst($('#modal')); }
function closeModal() { if($('#modal').hidden)return;$('#modal').hidden=true;if($('#drawer').hidden)$('#shade').hidden=true;restoreOverlayFocus(); }
function closeOverlays() { closeModal();closeDrawer(); }
function library() {
  let items=Object.values(state.favorites);
  const watching=Object.values(state.progress).filter(p=>p.meta?.id&&p.fraction>.01&&p.fraction<.97).sort((a,b)=>b.updated-a.updated);
  if(libraryView==='watch')items=watching.map(p=>p.meta);
  else items=[...items,...watching.map(p=>p.meta)];
  items=[...new Map(items.map(m=>[m.id,m])).values()];
  if(libraryType==='movie'||libraryType==='series')items=items.filter(m=>m.type===libraryType);
  if(['live','audio','other'].includes(libraryType))items=[];
  main.innerHTML=`<div class="section-head"><div><h1>Library</h1><p class="muted small">Saved on this TV. Ready when you are.</p></div>${button('Open a link',()=>openLink(),'','link')}</div>${searchField('librarySearch','Search your library…')}<div class="chips">${[['all','All'],['watch','Continue watching']].map(([value,label])=>button(label,()=>{libraryView=value;library();renderDone();},libraryView===value?'active':'')).join('')}</div><div class="chips">${[['all','All media'],['movie','Movies'],['series','TV shows'],['live','Live TV']].map(([value,label])=>button(label,()=>{libraryType=value;library();renderDone();},libraryType===value?'active':'')).join('')}</div><div id="libraryResults">${items.length?`<div class="grid">${items.map(m=>poster(m,false,libraryView==='watch'?watching.find(p=>p.meta.id===m.id):null)).join('')}</div>`:''}</div>`;
  if(['all','series'].includes(libraryType)&&libraryView==='all'){const saves=Object.values(state.episodeSaves||{});if(saves.length)$('#libraryResults').insertAdjacentHTML('beforeend',`<div class="section-head"><h2>Saved episodes</h2></div><div class="rail">${saves.map(save=>button(`${save.meta.name} · ${episodeLabel(save.episode)}`,()=>playTitle(save.meta,save.episode),'','play')).join('')}</div>`);}
  if(libraryType==='live'||(libraryType==='all'&&state.playlists.length))renderChannels($('#libraryResults'));
  if(!$('#libraryResults').textContent.trim())$('#libraryResults').innerHTML=empty('Your library starts here','Save a title or add a live TV playlist.','Explore',()=>navigate('explore'));
  $('#librarySearch').oninput=e=>{const q=e.target.value.toLowerCase();$('#libraryResults').querySelectorAll('.poster,.channel').forEach(el=>el.hidden=!el.textContent.toLowerCase().includes(q));};
}
function renderChannels(target) {
  for(const playlist of state.playlists) {
    target.insertAdjacentHTML('beforeend',`<div class="section-head"><h2>${esc(playlist.name)}</h2>${isRemote?'':button('Remove playlist',()=>confirmRemovePlaylist(playlist),'soft')}</div><div class="channel-grid">${playlist.channels.map(channel=>button('',()=>api('play',{url:channel.url,name:channel.name,key:`live:${playlist.id}:${channel.url}`}),'channel')).join('')}</div>`);
    const grid=target.lastElementChild;[...grid.children].forEach((el,i)=>{const channel=playlist.channels[i];el.innerHTML=img(channel.logo)+`<strong>${esc(channel.name)}</strong><span class="small">${esc(channel.group||'Live TV')}</span>`;});
  }
  if(!state.playlists.length)target.insertAdjacentHTML('beforeend',empty('Bring your channels together','Add an M3U playlist on your TV to watch live TV here.',isRemote?'':'Add playlist',()=>addPlaylist(),'tv'));
}
function bufferPage() {
  main.innerHTML=`<div class="section-head"><div><h1>Streaming</h1><p class="muted small">A small temporary buffer, cleared when you stop.</p></div></div>${state.transfers.length?state.transfers.map(job=>`<article class="stream-status" data-job="${esc(job.id)}"><div class="info"><h3>${esc(job.name)}</h3><p>${esc(statusText(job))}</p>${progressBar(job.progress||0)}<div class="actions">${button('Stop streaming',async()=>{await api('stop');state=await api('remove',{id:job.id});bufferPage();renderDone();})}${job.state==='failed'?button('Try again',()=>playJob(job)):''}${job.files?.length>1?button('Choose file',()=>filePicker(job)):''}</div></div></article>`).join(''):empty('Nothing playing','Choose a film or episode to start streaming.','Explore',()=>navigate('explore'))}`; updateBars();
}
function statusText(job) {
  if(job.state==='failed')return job.error||'Choose another source.';
  if(job.state==='metadata')return 'Finding peers and source details…';
  if(job.state==='starting')return 'Connecting to the source…';
  if(job.stalled)return 'Waiting for peers · Try another source if this continues';
  return `${job.state==='buffering'?'Buffering':'Streaming'} · Temporary buffer ${formatBytes(job.bufferBytes)} / ${formatBytes(job.bufferLimit||33554432)}${job.rate?` · ${formatBytes(job.rate)}/s`:''} · ${job.peers||0} peers`;
}
function filePicker(job) { chooser('Choose a file',job.files.map(f=>[f.index,`${f.name} · ${formatBytes(f.size)}`]),job.fileIndex,async index=>{await api('file',{id:job.id,index});await sync();bufferPage();renderDone();}); }
function openLink(value='') {
  showModal(`<h2>Open a link</h2><p>Paste a magnet link, a video page, a direct video address or an M3U playlist.</p><input id="linkInput" type="url" placeholder="https:// or magnet:?" value="${esc(value)}" spellcheck="false"><div class="actions">${button('Continue',()=>linkFlow($('#linkInput').value.trim()),'primary')}${button('Cancel',closeModal)}</div>`);
}
async function linkFlow(url) {
  if(!/^https?:\/\/|^magnet:\?/i.test(url))return toast('Enter a web address or magnet link.');
  if(/\.m3u(?:$|\?)/i.test(url))return isRemote?toast('Add the playlist in Yoink on your TV, then open it from Library.'):addPlaylist(url);
  if(/\.(mp4|mkv|m4v|mov|webm|m3u8|mp3|m4a|aac|flac|ts|m2ts)(?:$|\?)/i.test(url))return linkChoices(url,'Video',{url});
  if(url.startsWith('magnet:')||/\.torrent(?:$|\?)/i.test(url))return linkChoices(url,'Torrent');
  showModal(`<h2>Checking your link</h2><p><span class="loader"></span>Finding available video and audio…</p>${button('Cancel',()=>{sourceVersion++;closeModal();})}`);
  const token=++sourceVersion;
  try { const info=await api('linkInfo',{url});if(token!==sourceVersion)return;linkChoices(url,info.title||'Video',info); }
  catch(error) { if(token!==sourceVersion)return;showModal(`<h2>Open this address</h2><p>${esc(error.message)}</p><p>You can try direct playback or add this as a playlist.</p><div class="actions">${button('Play directly',async()=>{await api('play',{url,name:'Video',key:url});closeModal();},'primary','play')}${button('Add playlist',()=>addPlaylist(url),'','tv')}${button('Cancel',closeModal)}</div>`); }
}
function linkChoices(url,name,info=null) {
  showModal(`<h2>${esc(name)}</h2><p>Stream on your TV using a small temporary buffer.</p><div class="actions">${button(isRemote?'Play on TV':'Play',async()=>{
    if(url.startsWith('magnet:')||/\.torrent(?:$|\?)/i.test(url)){const job=await api('add',{uri:url,name,mode:'stream'});return playJob(job,{name,key:url,url});}
    const target=info?.url||info?.requested_formats?.find(f=>f.vcodec!=='none'&&f.acodec!=='none')?.url;
    if (!target) return toast('This page has no directly playable stream. Try another source or a direct video link.');
    await api('play',{url:target,name,key:url});closeModal();if(isRemote)await updateRemotePlayer();
  },'primary','play')}${button('Cancel',closeModal)}</div>`);
}
function addPlaylist(url='') {
  showModal(`<h2>Add live TV</h2><p>Enter your M3U playlist address. Channels will appear in Library.</p><label for="playlistName">Name</label><input id="playlistName" value="Live TV"><label for="playlistURL">Playlist address</label><input id="playlistURL" type="url" placeholder="https://…/playlist.m3u" value="${esc(url)}"><label>TV guide URL (optional)<input id="playlistGuide" type="url" placeholder="https://…/guide.xml"></label><div class="actions">${button('Add playlist',async()=>{const name=$('#playlistName').value,url=$('#playlistURL').value,guide=$('#playlistGuide').value.trim();showModal(`<h2>Adding channels</h2>${loading('Reading your playlist…')}`);state=await api('playlist',{url,name,guide});closeModal();libraryType='live';await navigate('library');},'primary')}${button('Cancel',closeModal)}</div>`);
}
function confirmRemovePlaylist(playlist) { showModal(`<h2>Remove ${esc(playlist.name)}?</h2><p>The playlist and its channels will be removed from this TV.</p><div class="actions">${button('Keep',closeModal)}${button('Remove',async()=>{state=await api('removePlaylist',{id:playlist.id});closeModal();library();renderDone();},'danger')}</div>`); }
async function spin() {
  showModal(`<h2>Something good is coming.</h2>${loading('Finding your next film…')}${button('Cancel',()=>{sourceVersion++;closeModal();})}`); const token=++sourceVersion;
  const items=(await api('browse',{type:'movie'})).items.filter(m=>!state.seen[epKey(m)]);
  if(token!==sourceVersion)return;
  if(!items.length){closeModal();return toast('No films are available. Try Explore.');}
  const m=items[Math.floor(Math.random()*items.length)];
  showModal(`<div class="pick">${img(m.poster)}<div><span class="eyebrow">Your pick tonight</span><h2>${esc(m.name)}</h2><p>${esc(m.releaseInfo||'')} ${m.imdbRating?`· IMDb ${esc(m.imdbRating)}`:''}</p></div></div><div class="actions">${button('View film',()=>{closeModal();showDetail(m);},'primary')}${button('Spin again',()=>spin(),'rainbow')}${button('Close',closeModal)}</div>`);
}
function addCollection() {
  showModal(`<h2>Make a collection</h2><p>Keep a favourite genre, year or type of film on Home.</p><label>Name<input id="collectionName" placeholder="Sunday thrillers"></label><label>Genre<select id="collectionGenre"><option value="">All genres</option>${genres.map(g=>`<option>${g}</option>`).join('')}</select></label><label>Media<select id="collectionType"><option value="movie">Movies</option><option value="series">TV series</option></select></label><label>Year<input id="collectionYear" type="number" placeholder="Any year"></label><div class="actions">${button('Add to Home',async()=>{const collection={id:`collection-${Date.now()}`,name:$('#collectionName').value.trim()||'My collection',genre:$('#collectionGenre').value,type:$('#collectionType').value,year:Number($('#collectionYear').value)||0};state=await api('carousels',{items:[...state.carousels,collection]});closeModal();navigate('home');},'primary')}${button('Cancel',closeModal)}</div>`);
}
async function removeCollection(id) { state=await api('carousels',{items:state.carousels.filter(c=>c.id!==id)});navigate('home'); }
function settings() {
  const s=state.settings;
  main.innerHTML=`<div class="section-head"><div><h1>Settings</h1><p class="muted small">Yoink ${esc(state.version)} · ${esc(state.device)}</p></div></div><div class="settings-grid"><section class="settings-card"><h2>Playback & storage</h2><p>This TV handles streaming and playback itself. Keep space free for Fire OS and other apps.</p><label>Preferred quality<select id="qualitySetting">${[1080,720,480,2160].map(q=>`<option value="${q}" ${q===(s.quality||1080)?'selected':''}>${q}p ${q===1080?'· Recommended':''}</option>`).join('')}</select></label><label>Play next episode<select id="autoplaySetting"><option value="yes" ${s.autoplay!==false?'selected':''}>On</option><option value="no" ${s.autoplay===false?'selected':''}>Off</option></select></label><p>${formatBytes(state.freeSpace)} free on this TV. Streaming uses a temporary buffer, usually up to 72 MB (128 MB maximum), cleared when playback stops.</p>${button('Save preferences',async()=>{state=await api('saveSettings',{...state.settings,quality:Number($('#qualitySetting').value),autoplay:$('#autoplaySetting').value==='yes'});toast('Preferences saved.');},'primary')}${button('Streaming status',()=>navigate('buffer'),'soft')}</section><section class="settings-card"><h2>Remote control</h2>${button('Use your phone',()=>api('phoneRemote'),'primary','phone')}<p>Use the direction buttons to move. Select opens or plays. Back returns to browsing while video continues in the mini player.</p><p>While watching, left and right skip ten seconds when controls are hidden. Play/Pause works throughout the app. Menu opens audio, captions and speed controls.</p>${button('Open live TV playlist',()=>addPlaylist(),'','tv')}<p>No account or Mac is required.</p></section><section class="settings-card"><h2>Sources</h2><p>Provider availability can vary. Change a provider address if its service moves.</p>${[['pirateBay','The Pirate Bay','https://apibay.org'],['yts','YTS','https://movies-api.accel.li'],['x1337','1337x','https://1337x.to'],['kickass','KickassTorrents','https://kickasstorrents.to']].map(([key,name,url])=>`<label>${esc(name)}<select id="${key}Enabled"><option value="yes" ${s[`${key}Enabled`]!==false?'selected':''}>Enabled</option><option value="no" ${s[`${key}Enabled`]===false?'selected':''}>Disabled</option></select><input id="${key}URL" type="url" value="${esc(s[`${key}URL`]||url)}"></label>`).join('')}${button('Save sources',saveProviders,'primary')}</section><section class="settings-card"><h2>About Yoink</h2><p>An independent TV edition of Yoink, designed for a remote and built to run directly on Fire TV.</p><p>Video and audio are played by LibVLC. Torrent transfers use libtorrent4j. Web links are inspected by yt-dlp for direct streaming.</p>${button('Open source notices',()=>notices())}${button('Quit Yoink',()=>api('quit'),'soft')}</section></div>`;
}
async function saveProviders() {
  const s={...state.settings};for(const key of ['pirateBay','yts','x1337','kickass']){s[`${key}Enabled`]=$(`#${key}Enabled`).value==='yes';const url=$(`#${key}URL`).value.trim().replace(/\/+$/,'');if(!/^https:\/\//i.test(url))return toast('Provider addresses must start with https://.');s[`${key}URL`]=url;}state=await api('saveSettings',s);toast('Source settings saved.');
}
function notices() { showModal(`<h2>Open source notices</h2><p>LibVLC · VideoLAN · LGPL 2.1 or later.<br>libtorrent4j · Alden Torres · MIT.<br>libtorrent · Arvid Norberg and contributors · BSD 3-Clause.<br>yt-dlp · Unlicense.<br>youtubedl-android · yausername and contributors · GPL 3.0.<br>OkHttp · Square · Apache 2.0.<br>jsoup · Jonathan Hedley · MIT.<br>NanoHTTPD · NanoHTTPD contributors · BSD 3-Clause.<br>JNA · JNA contributors · Apache 2.0.<br>ZXing · ZXing contributors · Apache 2.0.<br>Android AirPlay Server / UxPlay · GPL 3.0.<br>libplist / FFmpeg audio decoders · LGPL 2.1 or later.<br>OpenSSL / Oboe · Apache 2.0.<br>Kotlin and AndroidX · Apache 2.0.</p><p>Full notices and licence texts are included in the installation package. Source code and build instructions accompany this TV edition.</p>${button('Close',closeModal)}`); }
function spatial(event) {
  if (isRemote) return;
  if(!['ArrowUp','ArrowDown','ArrowLeft','ArrowRight'].includes(event.key))return;
  const current=document.activeElement;
  if(current.matches('select') || (current.matches('input') && ['ArrowLeft','ArrowRight'].includes(event.key)))return;
  const scope=!$('#modal').hidden?$('#modal'):!$('#drawer').hidden?$('#drawer'):document.body;
  const targets=focusables(scope);if(!targets.length)return;
  const rect=current.getBoundingClientRect();const x=rect.x+rect.width/2,y=rect.y+rect.height/2;
  const horizontal=['ArrowLeft','ArrowRight'].includes(event.key);const positive=['ArrowRight','ArrowDown'].includes(event.key);
  let eligible=targets.filter(el=>el!==current);
  const strip=current.closest('.rail,.chips');
  if(horizontal&&strip){const peers=focusables(strip);const i=peers.indexOf(current),next=peers[i+(positive?1:-1)];event.preventDefault();if(next)focusElement(next);return;}
  if(horizontal&&current.matches('.episode-play,.poster')){const group=current.closest('.episode-grid,.grid');if(group){const row=[...group.querySelectorAll(current.matches('.poster')?'.poster':'.episode-play:not(:disabled)')].filter(el=>{const r=el.getBoundingClientRect();return Math.abs(r.y+r.height/2-y)<Math.max(20,rect.height/3);});const i=row.indexOf(current),next=row[i+(positive?1:-1)];if(next){event.preventDefault();focusElement(next);return;}}}
  const candidates=eligible.map(el=>{const r=el.getBoundingClientRect(),dx=r.x+r.width/2-x,dy=r.y+r.height/2-y,forward=horizontal?dx:dy,cross=horizontal?dy:dx;const overlap=horizontal?(r.bottom>rect.top&&r.top<rect.bottom):(r.right>rect.left&&r.left<rect.right);return {el,forward,cross,score:Math.abs(forward)+(overlap?0:Math.abs(cross)*3+80)};}).filter(c=>positive?c.forward>5:c.forward< -5).sort((a,b)=>a.score-b.score);
  event.preventDefault();const target=candidates[0]?.el;if(target)focusElement(target);
}
document.addEventListener('keydown',spatial);
document.addEventListener('keydown',event=>{if(event.key==='Escape'||event.key==='BrowserBack'){event.preventDefault();back();}});
function back() {
  if(preparing){const id=preparing.id;preparing=null;guard(()=>api('cancelPlay',{id}));closeModal();return;}
  if(!$('#modal').hidden){sourceVersion++;closeModal();return;}
  if(!$('#drawer').hidden){closeDrawer();return;}
  if(page==='detail')return navigate(detailReturn,{restore:true});
  if(page!=='home')return navigate('home');
  if (!isRemote) return api('quit');
}
window.onNative=(name,data)=>guard(async()=>{
  if(name==='sourceAdjusting'||name==='sourceAdjusted')return toast(data.message);
  if(name==='back')return back();
  if(name==='navigate')return navigate(data.page);
  if(name==='menu'){const match=document.activeElement.closest?.('.sports-match');if(match)return sportsChannels(match.dataset.event);const episode=document.activeElement.closest?.('.episode');if(episode)return episode.querySelector('.episode-footer button').click();return navigate('settings');}
  if(name==='link')return openLink(data.url);
  if(name==='playerMode'){playerMode=data.mode;headerState();if(data.mode!=='full')focusPage({focus:playbackReturnFocus,restore:true});return;}
  if(name==='stopped'){sourceVersion++;const pending=preparing?.id;preparing=null;if(pending)await api('cancelPlay',{id:pending});closeOverlays();focusPage({focus:playbackReturnFocus,restore:true});return;}
  if(name==='playing'){playerMode='full';preparing=null;closeModal();headerState();if(page==='detail'&&meta?.id===data.meta?.id&&data.meta?.type==='series'){await sync();if(selectedSeason!==data.season)changeSeason(data.season);else{episodeGrid();updateBars();}}return;}
  if(name==='playbackError'){preparing=null;closeModal();toast(data.message);return;}
  if(name==='sources'){if(data.sports)return sportsChannels(data.sports.event||'');const m=data.meta;if(!m?.id)return toast('Sources are available for films and TV episodes.');return openSources(m,data.episode?data:null);}
  if(name==='ended'&&data.meta?.type==='series'){
    const token=++sourceVersion;await sync();if(state.settings.autoplay===false)return;
    const m=normalize(await api('detail',{id:data.meta.id,type:'series'}));
    if(token!==sourceVersion)return;
    const videos=(m.videos||[]).filter(v=>v.season>0&&v.episode>0).sort((a,b)=>a.season-b.season||a.episode-b.episode);
    const i=videos.findIndex(v=>v.season===data.season&&v.episode===data.episode),next=videos[i+1];
    if(i>=0&&next&&released(next)){toast(`Up next · ${next.title||episodeLabel(next)}`);return playTitle(m,next);}
  }
});
setInterval(()=>{if(document.hidden||remotePolling)return;remotePolling=true;guard(async()=>{
  await sync();
  if(preparing){const job=state.transfers.find(j=>j.id===preparing.id);if(job&&$('#preparingStatus')){$('#preparingStatus').innerHTML=`<p><span class="loader"></span>${esc(job.state==='metadata'?'Finding peers and file details…':job.stalled?'Waiting for peers. Try another source if this continues.':statusText(job))}</p>${progressBar(job.progress||0)}`;updateBars($('#preparingStatus'));}}
  if(page==='buffer'&&$('#modal').hidden&&$('#drawer').hidden){const key=focusKey(document.activeElement);bufferPage();if(key)focusElement(findFocus(key,main));}
}).catch(()=>{}).finally(()=>remotePolling=false);},2000);


let remotePolling = false;
async function updateRemotePlayer() {
  if (!isRemote) return;
  const p = await api('playback'); playerMode = p.open ? (p.mini?'mini':'full') : 'closed';
  $('#remotePlayer').hidden = !p.open;
  document.body.classList.toggle('has-player', !!p.open);
  $('#remoteTitle').textContent=p.name||'Playing on your TV';
  if(!$('#remoteChannels')){const b=document.createElement('button');b.id='remoteChannels';b.textContent='Channels';b.onclick=()=>guard(()=>sportsChannels(b.dataset.event));$('.remote-transport').append(b);}
  $('#remoteChannels').hidden=!p.sports?.event;$('#remoteChannels').dataset.event=p.sports?.event||'';
  $('#remoteRotate').hidden=!p.cast;
  $('#remoteSeek').hidden=!!p.mirroring||(p.live&&!p.seekable); $('.remote-transport').hidden=!!p.mirroring;
  $('#remoteToggle').textContent=p.playing?'Pause':'Play';
  $('#remoteTime').textContent=p.live?'LIVE':`${time(p.time||0)} / ${time(p.length||0)}`;
  const seek=$('#remoteSeek'); seek.disabled=!p.seekable; if(document.activeElement!==seek)seek.value=p.length?Math.round(p.time/p.length*1000):0;
}
if(isRemote){
  $('#remoteRotate').onclick=()=>guard(()=>api('rotateCast'));
  $('#remoteToggle').onclick=()=>guard(async()=>{$('#remoteToggle').textContent=$('#remoteToggle').textContent==='Pause'?'Play':'Pause';await api('control',{action:'toggle'});await updateRemotePlayer();});
  $('#remoteBack').onclick=()=>guard(()=>api('control',{action:'skip',seconds:-10}));
  $('#remoteForward').onclick=()=>guard(()=>api('control',{action:'skip',seconds:10}));
  $('#remoteStop').onclick=()=>guard(async()=>{if(localCast)await endLocalCast();else await api('control',{action:'stop'});await updateRemotePlayer();});
  $('#remoteSeek').onchange=e=>guard(()=>api('control',{action:'seek',fraction:Number(e.target.value)/1000}));
  document.addEventListener('visibilitychange',()=>{if(!document.hidden)guard(()=>sync());});
}

guard(()=>navigate('home'));

let phoneDownloadView = false;
let localCast = null;
const downloadSamples = new Map();
async function downloadTitle(m,v=null,source=null) {
  if(v&&!released(v))return toast(countdown(v));
  showModal(`<h2>Download to this device</h2><p>${esc(m.name)}${v?' · '+episodeLabel(v):''}</p><p class="muted small">${source?'Original file from the selected source.':'Choose a preferred quality; Yoink finds the closest available file.'} The file saves in your browser’s downloads, then Files. Nothing is saved permanently on the TV. Keep Yoink open on the TV.</p><div class="actions">${(source?[0]:[720,1080,2160]).map(q=>button(q?`${q}p`:'Download original file',async()=>{const job=await api('phoneDownload',{...playInfo(m,v),source,quality:q});closeDrawer();await downloadsMenu();},q===(state.settings.quality||1080)?'primary':'')).join('')}${button('Cancel',closeModal,'soft')}</div>`);
}
async function downloadsMenu() {
  phoneDownloadView=true;
  state.phoneDownloads=await api('phoneDownloads');
  showModal(`<h2>Downloads to this device</h2><div id="phoneDownloads"></div>${button('Done',()=>{phoneDownloadView=false;closeModal();},'soft')}`);
  renderPhoneDownloads();
}
function renderPhoneDownloads() {
  if(!isRemote)return;
  const jobs=state.phoneDownloads||[];
  $('#settingsButton').setAttribute('aria-label', jobs.length?'Downloads to this device · 1 active':'Downloads to this device');
  const box=$('#phoneDownloads'); if(!box||!phoneDownloadView)return;
  box.innerHTML=jobs.length?jobs.map(j=>{
    const now=Date.now(), old=downloadSamples.get(j.id), delivered=j.delivered||0;
    const rate=old&&now>old.at?(delivered-old.bytes)*1000/(now-old.at):0;
    downloadSamples.set(j.id,{at:now,bytes:delivered});
    const ready=!!j.downloadReady, failed=j.state==='failed';
    const age=Math.floor((now-j.created)/1000);
    const phase=failed?j.error:!ready?(j.state==='finding'?'Finding the strongest source…':j.stalled?'Waiting for peers…':'Preparing the first video buffer…'):
      j.progress>=1?'Sent to your browser. Check Downloads or Files.':j.receiving?'Sending to your browser…':'Ready to save';
    return `<article class="phone-download"><h3>${esc(j.name)}</h3><p role="status">${esc(phase)}</p>${ready?progressBar(j.progress||0):'<span class="loader"></span>'}<p class="muted small">${ready?`${formatBytes(delivered)} of ${formatBytes(j.size)}${rate>0?' · '+formatBytes(rate)+'/s · '+eta((j.size-delivered)/rate):''}`:`${age}s elapsed${j.peers?' · '+j.peers+' peers':''}${age>30?' · This source is taking a while. You can cancel and choose another.':''}`}</p>${ready?`<a class="download-save primary" href="${esc(j.url)}" download="${esc(j.fileName)}">${icon('download')}Save to this device</a><p class="muted small">${esc(j.fileName)} · Original audio included. Some formats need VLC on iPhone. Your browser handles saving and resuming the file.</p>`:''}<div class="actions">${button(j.progress>=1?'Clear transfer':failed?'Remove':'Cancel download',async()=>{await api('cancelDownload',{id:j.id});state.phoneDownloads=await api('phoneDownloads');renderPhoneDownloads();},'soft')}</div></article>`;
  }).join(''):'<p class="muted">Open a movie or an episode’s options and choose Download to this device.</p>';
  updateBars(box);
}
async function castMenu() {
  showModal(`<h2>Cast to Yoink TV</h2><p>Choose a photo or video from this device, or connect from Photos using AirPlay.</p><div class="actions">${button('Choose photo or video',()=>$('#castFile').click(),'primary','cast')}${button('Connect with AirPlay',async()=>{const receiver=await api('castInfo');showModal(`<h2>AirPlay is ready</h2>${receiver.code?`<p>AirPlay password</p><p class="airplay-code">${esc(receiver.code)}</p>`:''}<p>In Photos, open a photo or video, tap Share → AirPlay, then choose <strong>Yoink TV</strong>. Enter the code shown on the TV.</p><p class="muted small">You can also use Screen Mirroring in Control Centre. Both devices need the same Wi-Fi. Rotate is available in this remote while casting.</p>${button('Done',closeModal,'primary')}`);},'','phone')}${localCast?button('Stop casting',endLocalCast,'soft','close'):''}${button('Close',closeModal,'soft')}</div>`);
  if(!$('#castFile')) {
    const input=document.createElement('input');input.id='castFile';input.type='file';input.accept='image/*,video/*,audio/*';input.hidden=true;
    input.onchange=()=>guard(async()=>{const file=input.files[0];input.value='';if(file)await castFile(file);});document.body.append(input);
  }
}
async function postCast(path,body) {
  const response=await fetch(path,{method:'POST',headers:{'X-Yoink-Key':remoteKey,'Content-Type':'application/octet-stream'},body});
  if(!response.ok){const data=await response.json().catch(()=>({}));throw Error(data.error||'Casting stopped. Keep this page open on the phone.');}
}
async function castFile(file) {
  if(localCast)await endLocalCast();
  if(file.type.startsWith('image/')) {
    const url=URL.createObjectURL(file);
    try {
      const image=new Image();image.src=url;await image.decode();
      const scale=Math.min(1,1920/Math.max(image.naturalWidth,image.naturalHeight));
      const canvas=document.createElement('canvas');canvas.width=Math.max(1,Math.round(image.naturalWidth*scale));canvas.height=Math.max(1,Math.round(image.naturalHeight*scale));canvas.getContext('2d').drawImage(image,0,0,canvas.width,canvas.height);
      const blob=await new Promise(resolve=>canvas.toBlob(resolve,'image/jpeg',.9));if(!blob)throw Error('This photo could not be opened. Try Photos → AirPlay.');
      await postCast('/cast/photo',blob);closeModal();await updateRemotePlayer();
    } finally { URL.revokeObjectURL(url); }
    return;
  }
  const result=await api('castBegin',{name:file.name,size:file.size,mime:file.type});
  const cast={id:result.id,file,active:true};localCast=cast;closeModal();toast('Casting to TV. Keep this page open.');
  const serve=async()=>{
    try {
      while(cast.active) {
        const read=await api('castNext',{id:cast.id});
        if(read.stopped)break;
        if(read.id)await postCast(`/cast/${cast.id}/${read.id}`,file.slice(read.offset,read.offset+read.length));
      }
    }catch(e){if(cast.active){toast(e.message);await api('castStop').catch(()=>{});}}
    finally{cast.active=false;if(localCast===cast)localCast=null;}
  };
  serve();await updateRemotePlayer();
}
async function endLocalCast() { if(localCast)localCast.active=false;localCast=null;await api('castStop');closeModal();await updateRemotePlayer(); }
