'use strict';
let sportsView='today', sportsTeam=null, sportsData=null, sportsLoading=false, sportsDrawer=null, sportsRefreshAt=0,sportsWarmPolls=0;
function sportsIcon(label,fn,symbol){return `<button class="icon-button" aria-label="${esc(label)}" title="${esc(label)}" data-focus="${esc(symbol+':'+label)}" data-do="${action(fn)}">${icon(symbol)}</button>`;}
function sportsDate(ms,includeDay=true){return new Intl.DateTimeFormat(undefined,{...(includeDay?{weekday:'short',day:'numeric',month:'short'}:{}),hour:'2-digit',minute:'2-digit'}).format(new Date(ms));}
function sportsClub(c){return `<span class="sports-club">${img(c.logo,'club-crest')}<strong>${esc(c.name)}</strong></span>`;}
function sportsCanWatch(e){return e.state!=='post'&&(e.timeConfirmed!==false||e.state==='in')&&Date.now()>=e.start-30*60000&&Date.now()<e.start+4*3600000;}
async function sports(version=renderVersion,keepFocus=false){
  if(sportsTeam===null){sportsTeam=state.sportsPreferences?.team||'';if(sportsTeam)sportsView='upcoming';}
  sportsLoading=true;
  if(!keepFocus)main.innerHTML=loading('Loading football fixtures…');
  try{
    const result=await api('sportsBoard',{team:sportsTeam,view:sportsView,zone:Intl.DateTimeFormat().resolvedOptions().timeZone});
    if(version!==renderVersion||page!=='sports')return;
    sportsTeam=result.team;sportsData=result;sportsRefreshAt=Date.now();renderSports(keepFocus);
    if(!result.guideReady&&sportsWarmPolls++<4)setTimeout(()=>{if(page==='sports'&&version===renderVersion&&!sportsLoading&&!sportsDrawer&&$('#modal').hidden)sports(version,true).catch(()=>{});},1800);
  }catch(error){if(version===renderVersion&&page==='sports'){main.innerHTML=`<div class="sports-heading"><span class="eyebrow">Football, together</span><h1>Sports</h1></div>${empty('Fixtures couldn’t be loaded',error.message,'Try again',()=>sports(renderVersion),'sports')}`;renderDone();}}
  finally{sportsLoading=false;}
}
function renderSports(keepFocus=false){
  const old=focusKey(document.activeElement),scroll=main.scrollTop;const d=sportsData;
  const team=d.teams.find(t=>t.id===sportsTeam);
  const teamButton=`<button id="sportsTeam" class="sports-team" data-do="${action(sportsTeamPicker)}">${icon('sports')}<span>${esc(team?team.short||team.name:'Choose a team')}</span></button>`;
  main.innerHTML=`<div class="sports-heading"><div><span class="eyebrow">The beautiful game</span><h1>${team?esc(team.name):'Football, live.'}</h1><p class="muted">${team?'Your club. Every competition.':'Premier League fixtures, with channels checked before you watch.'}</p></div><div class="sports-tools">${teamButton}${button('Channels',()=>sportsChannels(),'soft','tv')}</div></div><div class="sports-filter-window"><div class="sports-filters chips" role="group" aria-label="Football schedule">${[['live','Live now'],['today','Today'],['upcoming',team?'Team schedule':'Next 7 days']].map(([key,label])=>`<button id="sports-${key}" data-key="sports-view-${key}" class="${sportsView===key?'active':''}" aria-pressed="${sportsView===key}" data-do="${action(()=>changeSportsView(key))}">${key==='live'?'<i class="live-dot" aria-hidden="true"></i>':''}${label}</button>`).join('')}</div></div>${d.stale?'<p class="sports-notice">Saved schedule · Connect to refresh match status.</p>':''}${d.warnings.length?`<p class="sports-notice">${esc(d.warnings[0])}</p>`:''}<div class="sports-section-label"><h2>${sportsView==='live'?'On the pitch':sportsView==='upcoming'?'Coming up':"Today’s matches"}</h2><span class="muted small">${d.events.length} ${d.events.length===1?'match':'matches'}${team?' · All competitions':' · Premier League'}</span></div><div id="sportsFixtures">${d.events.length?'<div class="sports-grid">'+d.events.map(sportsMatchCard).join('')+'</div>':empty(d.unavailable?'Schedule unavailable':sportsView==='live'?'No matches live right now':sportsView==='today'?'No matches today':'No upcoming fixtures available',d.unavailable?'The schedule service could not be reached. Please try again.':team?'Try another view or choose another club.':'Choose a team to include its cup and European fixtures.',d.unavailable?'Try again':sportsView==='upcoming'?'Choose a team':'See upcoming matches',()=>d.unavailable?sports(renderVersion):sportsView==='upcoming'?sportsTeamPicker():changeSportsView('upcoming'),'sports')}</div><p class="sports-footnote">Schedules: ESPN · Channel listings: community programme guides. Availability is checked when you press Watch. Commentary may vary by channel.</p>`;
  if(isRemote)requestAnimationFrame(()=>{const strip=main.querySelector('.sports-filters'),active=strip?.querySelector('.active');if(active&&strip){const right=active.getBoundingClientRect().right-strip.getBoundingClientRect().right;if(right>0)strip.scrollLeft+=right+5;}});
  if(keepFocus){main.scrollTop=scroll;if(!focusElement(findFocus(old,main)))focusPage({restore:true});}
  else renderDone();
}
function sportsMatchCard(e){
  const live=e.state==='in'&&!e.stale,finished=e.state==='post';const can=sportsCanWatch(e);
  const status=live?'Live':finished?'Full time':e.timeConfirmed===false?new Intl.DateTimeFormat(undefined,{weekday:'short',day:'numeric',month:'short'}).format(new Date(e.start))+' · Time TBC':sportsDate(e.start);
  const score=live||finished?`${esc(e.homeScore)} <span>–</span> ${esc(e.awayScore)}`:'<span>vs</span>';
  const hint=e.matchedChannels?`${e.matchedChannels} ${e.matchedChannels===1?'channel lists':'channels list'} this match`:'Channel listings checked on selection';
  return `<article class="sports-match ${live?'is-live':''}" data-event="${esc(e.id)}"><div class="sports-match-top"><span>${esc(e.competition||'Football')}</span><span class="sports-status ${live?'live':''}">${live?'<i class="live-dot"></i>':''}${esc(status)}</span></div><div class="sports-teams">${sportsClub(e.home)}<div class="sports-score">${score}${live?`<small>${esc(e.clock||e.status)}</small>`:''}</div>${sportsClub(e.away)}</div><div class="sports-match-bottom"><p>${esc(hint)}</p><div class="sports-match-actions">${button(finished?'Match finished':can?(isRemote?'Watch on TV':'Watch'):'View channels',()=>can?playSports(e):sportsChannels(e.id),'sports-watch '+(can?'primary':''),'play').replace('<button ',`<button data-key="sports-match-${esc(e.id)}" ${finished?'disabled':''} `)}${sportsIcon('Match channels',()=>sportsChannels(e.id),'more')}</div></div></article>`;
}
async function changeSportsView(view){sportsView=view;renderVersion++;main.scrollTop=0;await sports(renderVersion);}
function sportsTeamPicker(){
  if(!sportsData)return;
  chooser('Choose your team',[['','All Premier League teams'],...sportsData.teams.map(t=>[t.id,t.name])],sportsTeam,async id=>{
    sportsTeam=id;await api('sportsPreferences',{team:id});state.sportsPreferences={team:id};sportsView=id?'upcoming':'today';renderVersion++;main.scrollTop=0;await sports(renderVersion);
  });
}
async function playSports(e,channel=''){
  playbackReturnFocus=e?'key:sports-match-'+e.id:focusKey(document.activeElement);closeDrawer();
  const request=++sourceVersion;const pendingSports={id:'',sports:true};preparing=pendingSports;
  showModal(`<h2>Finding your match</h2><p>${esc(e?`${e.home.name} v ${e.away.name}`:'Checking this channel')}</p><p class="muted"><span class="loader"></span>Checking video and available backup channels…</p>${button('Cancel',()=>{sourceVersion++;preparing=null;guard(()=>api('cancelPlay'));closeModal();},'soft')}`);
  try{
    await api('sportsPlay',{event:e?.id||'',channel});
    if(request!==sourceVersion)return;
    preparing=null;closeModal();if(isRemote)await updateRemotePlayer();
  }catch(error){
    if(request!==sourceVersion)return;
    preparing=null;closeModal();toast(error.message);await sportsChannels(e?.id||'');
  }
}
async function sportsChannels(eventId='',refresh=false){
  const version=++sourceVersion;focusedBeforeOverlay=document.activeElement;sportsDrawer={event:eventId,data:null};
  $('#drawer').hidden=false;$('#shade').hidden=false;$('#drawer').innerHTML=loading(refresh?'Refreshing channels and guides…':'Finding match channels…');
  try{
    if(refresh)await api('sportsRefresh');
    const result=await api('sportsChannels',{event:eventId});if(version!==sourceVersion||$('#drawer').hidden)return;
    sportsDrawer.data=result;
    $('#drawer').innerHTML=`<div class="drawer-head"><div><span class="eyebrow">${result.event?'Match coverage':'Live sports'}</span><h2>${result.event?esc(result.event.home.short+' v '+result.event.away.short):'Channels'}</h2></div>${sportsIcon('Close',()=>{sportsDrawer=null;closeDrawer();},'close')}</div><p class="muted small">${result.event?(result.matched?'The programme guide lists this match on the channels below.':'No guide confirms this match yet. Other channels can be checked manually.'):'Public sports channels and sports channels from your playlists.'}</p><div class="field sports-channel-search">${icon('search')}<input id="sportsChannelSearch" type="search" placeholder="Find a channel…" aria-label="Find a sports channel"></div><div id="sportsChannelResults"></div><p class="muted small sports-source-note">${result.count} channel links · ${result.guides?'Programme guide connected':'No programme guide available'}${result.errors.length?' · Some sources unavailable':''}</p>${button('Refresh channels',()=>sportsChannels(eventId,true),'soft')}`;
    renderSportsChannels('');$('#sportsChannelSearch').oninput=e=>renderSportsChannels(e.target.value);
    focusFirst($('#drawer'));
  }catch(error){if(version===sourceVersion){$('#drawer').innerHTML=`<h2>Channels unavailable</h2><p>${esc(error.message)}</p>${button('Try again',()=>sportsChannels(eventId),'primary')}${button('Close',closeDrawer)}`;focusFirst($('#drawer'));}}
}
function renderSportsChannels(query){
  const d=sportsDrawer?.data;if(!d)return;
  const q=query.trim().toLowerCase();const list=d.channels.filter(c=>!q||c.name.toLowerCase().includes(q)).slice(0,60);
  let other=false;
  $('#sportsChannelResults').innerHTML=list.length?list.map(c=>{
    let head='';if(d.event&&!c.matched&&!other){other=true;head='<h3 class="sports-other">Other channels · programme unconfirmed</h3>';}
    return head+`<article class="sports-channel">${img(c.logo)}<div><strong>${esc(c.name)}</strong><p class="muted small">${esc(c.source)}${c.matched?' · Guide match':''}${c.working===false?' · Failed last check':''}</p></div>${button(d.event&&!sportsCanWatch(d.event)?'Preview':d.event&&!c.matched?'Try':isRemote?'Play on TV':'Play',()=>playSports(d.event,c.id),c.matched?'primary':'','play')}</article>`;
  }).join(''):'<p class="empty muted">No channels match your search.</p>';
}
setInterval(()=>{if(page!=='sports'||document.hidden||sportsLoading||sportsDrawer||!$('#modal').hidden||Date.now()-sportsRefreshAt<60000)return;sports(renderVersion,true).catch(()=>{});},15000);
