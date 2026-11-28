'use strict';
let sportsView='today',sportsTeam=null,sportsLeague=null,sportsData=null,sportsLoading=false,sportsDrawer=null,sportsRefreshAt=0,sportsWarmPolls=0,sportsLastMatch='';
function sportsIcon(label,fn,symbol){return `<button class="icon-button" aria-label="${esc(label)}" title="${esc(label)}" data-focus="${esc(symbol+':'+label)}" data-do="${action(fn)}">${icon(symbol)}</button>`;}
function sportsTool(label,fn,id,cls,symbol){return `<button id="${id}" class="${cls}" aria-label="${esc(label)}" title="${esc(label)}" data-do="${action(fn)}">${icon(symbol)}<span>${esc(label)}</span></button>`;}
function sportsDate(ms){return new Intl.DateTimeFormat(undefined,{weekday:'short',day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'}).format(new Date(ms));}
function sportsClub(c){return `<span class="sports-club">${img(c.logo,'club-crest')}<strong>${esc(c.short||c.name)}</strong></span>`;}
function sportsCanWatch(e){return !e.stale&&e.state!=='post'&&(e.timeConfirmed!==false||e.state==='in')&&(e.state==='in'||Date.now()>=e.start-30*60000&&Date.now()<e.start+4*3600000);}
function sportsCountdown(e){
  if(e.state==='post')return 'Full time';if(e.state==='in'&&!e.stale)return 'Live now';if(e.timeConfirmed===false)return 'Kickoff time TBC';
  let seconds=Math.max(0,Math.floor((e.start-Date.now())/1000));if(!seconds)return 'Kickoff · awaiting update';
  const days=Math.floor(seconds/86400);seconds%=86400;const hours=Math.floor(seconds/3600),minutes=Math.floor(seconds%3600/60),s=seconds%60;
  return `${days?days+'d ':''}${String(hours).padStart(2,'0')}:${String(minutes).padStart(2,'0')}:${String(s).padStart(2,'0')} to kickoff`;
}
async function sports(version=renderVersion,keepFocus=false){
  if(sportsTeam===null){sportsTeam=state.sportsPreferences?.team||'';sportsLeague=state.sportsPreferences?.league||'eng.1';if(sportsTeam)sportsView='upcoming';}
  sportsLoading=true;if(!keepFocus&&!sportsData)main.innerHTML=loading('Loading football fixtures…');
  try{
    const result=await api('sportsBoard',{team:sportsTeam,league:sportsLeague,view:sportsView,zone:Intl.DateTimeFormat().resolvedOptions().timeZone});
    if(version!==renderVersion||page!=='sports')return;
    sportsTeam=result.team;sportsLeague=result.league||sportsLeague;sportsData=result;sportsRefreshAt=Date.now();renderSports(keepFocus);
    if(!result.guideReady&&sportsWarmPolls++<4)setTimeout(()=>{if(page==='sports'&&version===renderVersion&&!sportsLoading&&!sportsDrawer&&$('#modal').hidden)sports(version,true).catch(()=>{});},1800);
  }catch(error){if(version===renderVersion&&page==='sports'){if(sportsData){toast(error.message);return;}main.innerHTML=`<h1>Sports</h1>${empty('Fixtures couldn’t be loaded',error.message,'Try again',()=>sports(renderVersion),'sports')}`;renderDone();}}
  finally{sportsLoading=false;}
}
function renderSports(keepFocus=false){
  const old=focusKey(document.activeElement),left=$('#sportsRail')?.scrollLeft||0,d=sportsData;
  const team=d.teams.find(t=>t.id===sportsTeam),league=d.leagues?.find(l=>l.id===sportsLeague)?.name||'Premier League';
  const events=[...d.events].sort((a,b)=>(a.state==='in'?-1:0)-(b.state==='in'?-1:0));
  main.innerHTML=`<section class="sports-shell"><div class="sports-heading"><div><span class="eyebrow">${esc(team?'Your club · Every competition':league)}</span><h1 title="${esc(team?.name||'Football, live.')}">${esc(team?.name||'Football, live.')}</h1></div></div><div class="sports-toolbar"><div class="sports-tools">${sportsTool(league,sportsLeaguePicker,'sportsLeague','sports-league','sports')}${sportsTool(team?.short||team?.name||'Choose a team',sportsTeamPicker,'sportsTeam','sports-team','search')}${sportsTool('Channels',()=>sportsChannels(),'sportsAllChannels','soft','tv')}</div><div class="sports-filter-window"><div class="sports-filters chips" role="group" aria-label="Football schedule">${[['live','Live now'],['today','Today'],['upcoming',team?'Team schedule':'Next 7 days']].map(([key,label])=>`<button id="sports-${key}" data-key="sports-view-${key}" class="${sportsView===key?'active':''}" aria-pressed="${sportsView===key}" data-do="${action(()=>changeSportsView(key))}">${key==='live'?'<i class="live-dot" aria-hidden="true"></i>':''}${label}</button>`).join('')}</div></div></div><section class="sports-match-section"><div class="sports-section-label"><h2>${sportsView==='live'?'Live now':sportsView==='upcoming'?'Coming up':"Today’s matches"}</h2><span class="muted small">${events.length} ${events.length===1?'match':'matches'}${d.stale?' · Saved schedule':''}${d.warnings?.length?' · Some fixtures unavailable':''}</span><div class="sports-rail-controls">${sportsIcon('Previous matches',()=>scrollSports(-1),'back')}${sportsIcon('Next matches',()=>scrollSports(1),'next')}</div></div><div id="sportsFixtures">${events.length?'<div id="sportsRail" class="sports-grid sports-rail" aria-label="Matches · scroll left or right">'+events.map(sportsMatchCard).join('')+'</div>':empty(d.unavailable?'Schedule unavailable':sportsView==='live'?'No matches live right now':'No fixtures in this view',d.unavailable?'Please try again.':'Choose another day, league or team.',d.unavailable?'Try again':'See upcoming matches',()=>d.unavailable?sports(renderVersion):changeSportsView('upcoming'),'sports')}</div></section><p class="sports-footnote">${d.stale?'Saved schedule. ':''}Channels available anytime · Match coverage depends on available feeds.</p></section>`;
  if(keepFocus){if($('#sportsRail'))$('#sportsRail').scrollLeft=left;if(!focusElement(findFocus(old,main)))focusPage({restore:true});}else renderDone();
  main.scrollTop=0;
}
function sportsMatchCard(e){
  const live=e.state==='in'&&!e.stale,finished=e.state==='post';
  const score=live||finished?`${esc(e.homeScore)} <span>–</span> ${esc(e.awayScore)}`:'<span>vs</span>';
  return `<article class="sports-match ${live?'is-live':''}" data-event="${esc(e.id)}"><div class="sports-match-top"><span>${esc(e.competition||'Football')}</span>${live?'<span class="sports-status live"><i class="live-dot"></i>Live now</span>':''}</div><div class="sports-teams">${sportsClub(e.home)}<div class="sports-score">${score}${live?`<small>${esc(e.clock||'In play')}</small>`:''}</div>${sportsClub(e.away)}</div><div class="sports-match-bottom"><p class="sports-kickoff" data-countdown="${esc(e.id)}">${esc(live?'In play':sportsCountdown(e))}</p>${!live?`<time>${esc(sportsDate(e.start))}${e.timeConfirmed===false?' · TBC':''}</time>`:''}<div class="sports-match-actions">${button(live?'Watch Now':finished?'Match channels':'View channels',()=>live?playSports(e):sportsChannels(e.id),'sports-watch '+(live?'primary':''),'play').replace('<button ',`<button data-key="sports-match-${esc(e.id)}" `)}</div></div></article>`;
}
function scrollSports(direction){const rail=$('#sportsRail');if(rail)rail.scrollBy({left:direction*Math.max(200,rail.clientWidth*.7),behavior:'smooth'});}
async function changeSportsView(view){sportsView=view;sportsWarmPolls=0;renderVersion++;await sports(renderVersion);}
function sportsLeaguePicker(){
  chooser('Choose a league',(sportsData.leagues||[{id:'eng.1',name:'Premier League'}]).map(l=>[l.id,l.name]),sportsLeague,async id=>{sportsLeague=id;sportsTeam='';state.sportsPreferences=await api('sportsPreferences',{team:'',league:id});sportsView='today';sportsWarmPolls=0;renderVersion++;await sports(renderVersion);});
}
async function sportsTeamPicker(){
  const token=renderVersion;
  showModal(`<h2>Choose your team</h2><p class="muted small">Search clubs across UK and European leagues.</p><div class="field sports-channel-search">${icon('search')}<input id="sportsTeamSearch" type="search" aria-label="Find a team" placeholder="Find a team…"></div><div id="sportsTeamResults">${loading('Loading teams…')}</div>${button('Close',closeModal,'soft')}`);
  const query=$('#sportsTeamSearch');query.onkeydown=e=>{if(e.key==='Enter'){e.preventDefault();e.stopPropagation();focusElement($('#sportsTeamResults button'));}};
  let data;
  try{data=await api('sportsTeams',{});}catch(error){if($('#sportsTeamResults'))$('#sportsTeamResults').innerHTML=`<p>${esc(error.message)}</p>`;return;}
  if(token!==renderVersion||!$('#sportsTeamResults'))return;
  const render=()=>{
    const q=query.value.trim().toLowerCase();const teams=data.teams.filter(t=>!q||t.name.toLowerCase().includes(q));
    $('#sportsTeamResults').innerHTML=button('All teams in this league',()=>pickTeam('',sportsLeague),'menu-item '+(!sportsTeam?'active':''))+teams.map(t=>button(t.name,()=>pickTeam(t.id,t.league||sportsLeague),'menu-item '+(t.id===sportsTeam?'active':'')).replace('<button ',`<button data-team="${esc(t.id)}" `)).join('')+(data.unavailable?.length?'<p class="muted small">Some leagues could not be updated.</p>':'');
  };
  query.oninput=render;render();if(!isRemote)focusElement($('#sportsTeamResults .active')||query);
}
async function pickTeam(id,league){closeModal();sportsTeam=id;sportsLeague=league;state.sportsPreferences=await api('sportsPreferences',{team:id,league});sportsView=id?'upcoming':'today';sportsWarmPolls=0;renderVersion++;await sports(renderVersion);}
async function playSports(e,channel=''){
  playbackReturnFocus=e?'key:sports-match-'+e.id:focusKey(document.activeElement);closeDrawer();
  const request=++sourceVersion;preparing={id:'',sports:true};
  showModal(`<h2>${channel?'Opening channel':'Finding your match'}</h2><p>${esc(e?`${e.home.name} v ${e.away.name}`:'Live TV · available at any time')}</p><p class="muted"><span class="loader"></span>Checking available streams…</p>${button('Cancel',()=>{sourceVersion++;preparing=null;guard(()=>api('cancelPlay'));closeModal();},'soft')}`);
  try{
    await api('sportsPlay',{event:e?.id||'',channel});if(request!==sourceVersion)return;
    preparing=null;closeModal();if(isRemote)await updateRemotePlayer();
  }catch(error){if(request!==sourceVersion)return;preparing=null;closeModal();await sportsChannels(e?.id||'');toast(error.message);}
}
function sportsBroadcasters(event){
  if(!event?.broadcasts?.length)return '';
  const rows=event.broadcasts.map(b=>[b.name,b.region?.toUpperCase(),b.language].filter(Boolean).join(' · '));
  return `<div class="sports-broadcasters"><strong>Listed broadcasters</strong><p class="muted small">${rows.map(esc).join('<br>')}</p><p class="muted small">A service listing is not a verified playable channel.</p></div>`;
}
async function sportsChannels(eventId='',refresh=false){
  const version=++sourceVersion;focusedBeforeOverlay=document.activeElement;sportsDrawer={event:eventId,data:null};
  $('#drawer').hidden=false;$('#shade').hidden=false;$('#drawer').innerHTML=loading(refresh?'Refreshing channels…':'Loading channels…');
  try{
    if(refresh)await api('sportsRefresh');const result=await api('sportsChannels',{event:eventId});if(version!==sourceVersion||$('#drawer').hidden)return;
    sportsDrawer.data=result;
    $('#drawer').innerHTML=`<div class="drawer-head"><div><span class="eyebrow">${result.event?'Match coverage':'Live TV · Anytime'}</span><h2>${result.event?esc(result.event.home.short+' v '+result.event.away.short):'Channels by country'}</h2></div>${sportsIcon('Close',closeDrawer,'close')}</div><p id="sportsMatchHint" class="muted small">${result.event?(result.matched?'Channels listing this match appear first.':'No available feed is confirmed for this match yet. Listed broadcasters and other channels are below.'):'Choose a broadcast country, then a channel. A match is never required.'}</p>${sportsBroadcasters(result.event)}<div class="field sports-channel-search">${icon('search')}<input id="sportsChannelSearch" type="search" placeholder="Channel, country or language…" aria-label="Find a sports channel"></div><div id="sportsChannelResults"></div><p class="muted small sports-source-note">${result.count} channels · ${result.guides?'Programme guide connected':'No guide available'}${result.errors.length?' · Some sources unavailable':''}<br>Languages are from channel listings; actual audio may differ.</p>${button('Refresh channels',()=>sportsChannels(eventId,true),'soft')}`;
    renderSportsChannels('');$('#sportsChannelSearch').oninput=e=>renderSportsChannels(e.target.value);focusFirst($('#drawer'));if(result.guidesUpdating)pollSportsGuides(version,eventId);
  }catch(error){if(version===sourceVersion){$('#drawer').innerHTML=`<h2>Channels unavailable</h2><p>${esc(error.message)}</p>${button('Try again',()=>sportsChannels(eventId),'primary')}${button('Close',closeDrawer)}`;focusFirst($('#drawer'));}}
}
function pollSportsGuides(version,eventId){
  setTimeout(async()=>{
    if(version!==sourceVersion||!sportsDrawer||$('#drawer').hidden)return;
    try{
      const result=await api('sportsChannels',{event:eventId});
      if(version!==sourceVersion||!sportsDrawer||$('#drawer').hidden)return;
      const old=focusKey(document.activeElement),inResults=!!document.activeElement.closest('#sportsChannelResults');
      sportsDrawer.data=result;renderSportsChannels($('#sportsChannelSearch')?.value||'');
      if(inResults)focusElement(findFocus(old,$('#drawer'))||$('#sportsChannelSearch'));
      if(result.event&&$('#sportsMatchHint'))$('#sportsMatchHint').textContent=result.matched?'Channels listing this match appear first.':result.guidesUpdating?'Checking international programme guides…':'No available feed is confirmed for this match yet. Listed broadcasters and other channels are below.';
      if(result.guidesUpdating)pollSportsGuides(version,eventId);
    }catch{}
  },3000);
}
function renderSportsChannels(query){
  const d=sportsDrawer?.data;if(!d)return;
  const q=query.trim().toLowerCase(),list=d.channels.filter(c=>!q||`${c.name} ${c.countryName||''} ${c.languageName||''}`.toLowerCase().includes(q));
  const groups=new Map();
  for(const c of list){const key=d.event&&c.matched?'Showing this match':c.countryName||'Country unknown';if(!groups.has(key))groups.set(key,[]);groups.get(key).push(c);}
  $('#sportsChannelResults').innerHTML=groups.size?[...groups].map(([label,channels])=>`<section class="sports-country"><h3>${esc(label)}${d.event&&label!=='Showing this match'?' · programme unconfirmed':''}</h3>${channels.map(c=>`<article class="sports-channel">${img(c.logo)}<div><strong>${esc(c.name)}</strong><p class="muted small">${esc(c.languageName||'Language unknown')} · ${esc(c.countryName||'Country unknown')}${c.working===true?' · Video checked':c.working===false?' · Unavailable on last check':''}${c.streams>1?' · '+c.streams+' streams':''}${c.error?' · '+esc(c.error):''}</p></div>${button(isRemote?'Play on TV':'Play',()=>playSports(d.event,c.id),c.matched?'primary':'','play').replace('<button ',`<button data-key="sports-channel-${esc(c.id)}" `)}</article>`).join('')}</section>`).join(''):'<p class="empty muted">No channels match your search.</p>';
}
// A match is one remote stop: Left/Right move by card, Up always returns to the fixed filters.
document.addEventListener('keydown',event=>{
  if(isRemote||page!=='sports'||!$('#modal').hidden||!$('#drawer').hidden)return;
  const active=document.activeElement,card=active.closest('.sports-match');
  if(card){
    const cards=[...main.querySelectorAll('.sports-watch')],index=cards.indexOf(active);
    if(event.key==='ArrowLeft'||event.key==='ArrowRight'){event.preventDefault();event.stopImmediatePropagation();focusElement(cards[Math.max(0,Math.min(cards.length-1,index+(event.key==='ArrowLeft'?-1:1)))]);}
    else if(event.key==='ArrowUp'){event.preventDefault();event.stopImmediatePropagation();sportsLastMatch=focusKey(active);focusElement(main.querySelector('.sports-filters .active'));}
  }else if(event.key==='ArrowDown'&&active.closest('.sports-filters')){event.preventDefault();event.stopImmediatePropagation();focusElement(findFocus(sportsLastMatch,main)||defaultPageFocus());}
},true);
setInterval(()=>{if(page==='sports'&&sportsData){for(const el of main.querySelectorAll('[data-countdown]')){const e=sportsData.events.find(e=>e.id===el.dataset.countdown);if(e)el.textContent=e.state==='in'&&!e.stale?'In play':sportsCountdown(e);}}},1000);
setInterval(()=>{if(page!=='sports'||document.hidden||sportsLoading||sportsDrawer||!$('#modal').hidden||Date.now()-sportsRefreshAt<30000)return;sports(renderVersion,true).catch(()=>{});},10000);
