'use strict';
/*
 * Running Coach – web app for VIEW-01/VIEW-03 "Training plan" (Feature-004 "Complete workout").
 *
 * The filters Today (#/), Week (#/week/<n>) and Workout (#/workout/<week>/<day>) are UI only and store no Event.
 * The commands are sent to the server: CMD-01 "Mark workout completed", CMD-03 "Complete with Garmin activity", CMD-02 "Undo
 * workout completion" and CMD-04 "Set completed activity details" (VIEW-05). The completion button opens a choice: a Garmin
 * activity from the Garmin list (CMD-03) or none (CMD-01). VIEW-04 shows the Completed activity from Garmin after EVT-04, and
 * VIEW-06 the entered one after EVT-05. The texts are in English (Feature-004, B4).
 *
 * Feature-008 "Manage app settings": VIEW-01 "Athlete Settings" (#/settings) is opened from the Profile tab and
 * performs CMD-02 "Set Garmin Connect API key". The key is never shown again.
 *
 * Feature-010 "Reset password": the Profile tab shows the link to VIEW-01 "Users" (/admin/users) only to the admin
 * (GET /api/current-user).
 *
 * The Profile tab (#/profile) is Feature-002 VIEW-01 "Athlete running profile": CMD-01 "Set LT HR and LT Pace",
 * CMD-02 "Set current weekly distance" and CMD-03 "Set available days". The zones (EVT-05) are read-only.
 *
 * The Statistics tab (#/statistics) is Feature-011 VIEW-01 "Statistics": plan compliance, planned and run km per week and the
 * weekly training load. It only shows information.
 *
 * The Goals tab (#/goals) is Feature-006 VIEW-01 "Goals": CMD-01 "Set primary goal", CMD-02 "Plan test races",
 * CMD-03 "Remove primary goal" (SVC-01 then sets "Run longer", CMD-04 → EVT-05) and CMD-05 "Set plan start".
 *
 * Feature-007 "Approve LT after race": VIEW-01 "Race result" (#/race-result) with CMD-01 "Record race result" and VIEW-02
 * "LT proposal" (#/lt-proposal) with CMD-03 "Approve LT" and CMD-04 "Reject LT". Both belong to the Goals tab, where the test
 * races and the primary goal are. The athlete is sent to VIEW-02 when EVT-02 "LT proposed" has been stored, and Today shows a
 * message from the day after a race until the result has been recorded.
 */

const DAYS=['Monday','Tuesday','Wednesday','Thursday','Friday','Saturday','Sunday'];
const SD=['Mon','Tue','Wed','Thu','Fri','Sat','Sun'];
const MON=['January','February','March','April','May','June','July','August','September','October','November','December'];
const MS=['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];

/* The workout types and their colours; Test race and Race share a colour (Feature-004) */
const TYPE={SPEED:'Speed',THRESHOLD:'Threshold',TEMPO:'Tempo',LONG_RUN:'Long run',EASY:'Easy',TEST_RACE:'Test race',RACE:'Race',RECOVERY:'Recovery run'};
const COL={SPEED:'var(--speed)',THRESHOLD:'var(--thr)',TEMPO:'var(--tempo)',LONG_RUN:'var(--long)',EASY:'var(--easy)',TEST_RACE:'var(--test)',RACE:'var(--test)',RECOVERY:'var(--recovery)'};
/* The types of the activity steps: label and colour class from the design system */
const KIND={WARM_UP:['Warm-up','warm'],RUN:['Run','run'],RECOVERY:['Recovery','rec'],REST:['Rest','rest'],COOL_DOWN:['Cool-down','cool']};

const SAVE_ERROR='Could not save. Try again.';

let PLAN=null;          // TrainingPlanView from GET /api/training-plan
let LOAD_ERROR=false;
let MISSING=null;       // what the athlete is missing before the engine can build a training plan (204 from GET /api/training-plan)
const ERRORS={};        // workout ID → message when a command could not be saved

/* ============ Calendar ============ */
function parseDate(s){const [y,m,d]=s.split('-').map(Number);return new Date(y,m-1,d)}
function iso(x){return x.getFullYear()+'-'+String(x.getMonth()+1).padStart(2,'0')+'-'+String(x.getDate()).padStart(2,'0')}
/* ?date=YYYY-MM-DD replaces today's date (for testing and review) */
function todayDate(){
  const q=new URLSearchParams(location.search).get('date');
  if(q&&/^\d{4}-\d{2}-\d{2}$/.test(q)&&!isNaN(parseDate(q)))return parseDate(q);
  const t=new Date();return new Date(t.getFullYear(),t.getMonth(),t.getDate());
}
function dLong(x){return x.getDate()+' '+MON[x.getMonth()]}
function dShort(x){return x.getDate()+' '+MS[x.getMonth()]}
function dayName(x){return DAYS[(x.getDay()+6)%7]}

/* ============ Lookups in the training plan ============ */
const NW=()=>PLAN.weeks.length;
function week(n){return PLAN.weeks[n-1]}
function workoutAt(w,d){const wk=week(w);return wk&&wk.days[d]?wk.days[d].workout:null}
function findWorkout(id){for(const w of PLAN.weeks)for(const d of w.days)if(d.workout&&d.workout.id===id)return d.workout;return null}

/* The most recently shown week is remembered on the device per training plan (UI state, no Event) */
const key=k=>PLAN.id+'-'+k;
function lastWeek(){
  if(!PLAN)return 1;
  try{const v=+localStorage.getItem(key('week'));if(v>=1&&v<=NW())return v}catch(e){}
  return PLAN.today.currentWeek;
}
function saveWeek(n){try{localStorage.setItem(key('week'),n)}catch(e){}}

/* ============ API ============ */
const enc=encodeURIComponent;
function cookie(name){const m=document.cookie.match('(?:^|; )'+name+'=([^;]*)');return m?decodeURIComponent(m[1]):''}
async function api(method,path,body){
  const headers={'Accept':'application/json'};
  if(method!=='GET'){headers['X-XSRF-TOKEN']=cookie('XSRF-TOKEN');if(body)headers['Content-Type']='application/json'}
  const res=await fetch(path,{method,headers,body:body?JSON.stringify(body):undefined,credentials:'same-origin'});
  if(res.status===401){location.href='/login';throw new Error('Not logged in')}
  if(!res.ok){
    /* A 400 from Feature-002's commands has the reason in the Problem Details' detail */
    const err=new Error('HTTP '+res.status);err.status=res.status;
    try{const j=await res.json();err.detail=j.detail;err.code=j.code}catch(e){}
    throw err;
  }
  return res.status===204?null:res.json();
}
let HEALTH=null;        // Feature-016: HealthDataConsent from GET /api/health-data-consent
async function load(){
  const [plan,health]=await Promise.all([api('GET','/api/training-plan?date='+iso(todayDate())),api('GET','/api/health-data-consent').catch(()=>HEALTH)]);
  PLAN=plan;HEALTH=health;LOAD_ERROR=false;MISSING=PLAN?null:await api('GET','/api/training-plan/missing');
}
const paused=()=>!!(HEALTH&&!HEALTH.consent);
/* Feature-016: while there is no consent to health data, Today says that the health features are paused */
function pausedNoticeHTML(){
  return paused()?`<div class="notice"><h3>Health features are paused</h3><p>Without your consent to health data, NextStep does not use your heart rate, LT, zones or activities: workouts can only be marked as completed, and the training plan and coach feedback are not updated. Your stored data is kept and shown again when you give the consent.</p>
    <button type="button" class="navbtn wide" onclick="go('#/settings')">Athlete settings: health data ›</button></div>`:'';
}
/* Fetches the training plan again and only renders if something has changed (so a half-filled form is kept) */
async function refresh(force){
  const before=JSON.stringify(PLAN);
  try{await load()}catch(e){}
  if(force||JSON.stringify(PLAN)!==before)render(true);
}
/* Feature-003: after a Save the web app fetches the training plan again. SVC-01 "Training plan engine" reacts to the Save's
   stimuli when the plan is fetched after the last command, so it is calculated once (B6), and Today and Plan show the new plan */
function reloadPlan(){return refresh(false)}
const command=(id,name,body)=>api('POST',`/api/training-plans/${enc(PLAN.id)}/workouts/${enc(id)}/${name}`,body);
/* Feature-012 CMD-01 "Assess workout" in the Coach app */
const coachFeedback=id=>api('POST',`/api/coach/feedback/${enc(PLAN.id)}/${enc(id)}`);

/* CMD-01 / CMD-02: the button toggles between "Mark as completed" and "✓ Completed". If it cannot be saved,
   the athlete is told, and the button keeps its state. CMD-01 is performed from the choice in completeWorkout. */
async function toggleDone(id){
  const s=findWorkout(id);if(!s)return;
  try{
    await command(id,s.completed?'undo-workout-completion':'mark-workout-completed');
    delete ERRORS[id];
    s.completed=!s.completed;if(!s.completed)s.completedActivity=null;
  }catch(e){ERRORS[id]=SAVE_ERROR}
  await refresh(true);
}

/* CMD-04 "Set completed activity details" from VIEW-05: Duration (seconds) and Distance (km) */
function parseDuration(t){
  t=t.trim();
  const m=t.match(/^(?:(\d+):)?(\d{1,3}):(\d{2})$/);
  if(m){const h=+(m[1]||0),mi=+m[2],se=+m[3];if(se<60&&(m[1]===undefined||mi<60))return h*3600+mi*60+se}
  return null;
}
function parseKm(t){t=t.trim().replace(',','.');return /^\d+(\.\d+)?$/.test(t)?+t:null}
async function saveDetails(e,id){
  e.preventDefault();
  const f=e.target, err=f.querySelector('.formerror');
  const duration=parseDuration(f.elements.duration.value), distance=parseKm(f.elements.distance.value);
  if(!duration||!distance){err.textContent='Enter the duration as h:mm:ss or mm:ss and the distance in km.';err.hidden=false;return false}
  const opt=n=>f.elements[n].value===''?null:+f.elements[n].value;
  try{await command(id,'set-completed-activity-details',{duration,distance,effort:opt('effort'),feel:opt('feel')});delete ERRORS[id]}
  catch(x){err.textContent=SAVE_ERROR;err.hidden=false;return false}
  await refresh(true);
  awaitFeedback(id);
  return false;
}
function fmtDuration(sec){
  const h=Math.floor(sec/3600),m=Math.floor(sec%3600/60),s=sec%60,p=n=>String(n).padStart(2,'0');
  return h?`${h}:${p(m)}:${p(s)}`:`${m}:${p(s)}`;
}

/* ============ CMD-03 "Complete with Garmin activity" and the Garmin list (Feature-004) ============ */
/* The "Mark as completed" button lets the athlete choose the Garmin activity that was run (CMD-03), or complete without one
   (CMD-01). The list is the athlete's runs from the last 7 days that have not been chosen, newest first. */
let PICK=null;   // the choice in the dialog: {id, list, failed, error, code, saving}

function completeWorkout(id){
  PICK={id,list:null,failed:false,error:'',code:'',saving:false};
  showPick();
  if(!paused())loadGarminList();
}
async function loadGarminList(){
  const p=PICK;if(!p)return;
  p.list=null;p.failed=false;showPick();
  try{const l=await api('GET','/api/garmin-activities?date='+iso(todayDate()));if(PICK===p){p.list=l;showPick()}}
  catch(e){if(PICK===p){p.failed=true;showPick()}}
}
function km(v){return (+v).toFixed(2)+' km'}
/* "2026-11-10T17:30:00" (local time from Garmin) */
function localDateTime(s){const m=String(s||'').match(/^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/);return m?new Date(+m[1],m[2]-1,+m[3],+m[4],+m[5]):null}
function hhmm(x){return String(x.getHours()).padStart(2,'0')+':'+String(x.getMinutes()).padStart(2,'0')}
function whenText(s){const x=localDateTime(s);return x?`${SD[(x.getDay()+6)%7]} ${dShort(x)} · ${hhmm(x)}`:''}
const SETTINGS_BUTTON=`<button type="button" class="navbtn wide" onclick="closePick();go('#/settings')">Athlete settings</button>`;
/* Each row shows date and time, name, type, distance, duration and average pace */
function garminRowHTML(a,disabled){
  const facts=[a.activityType,a.distance!=null?km(a.distance):null,a.duration!=null?fmtDuration(a.duration):null,a.averagePace!=null?fmtPace(a.averagePace)+' /km':null].filter(Boolean);
  return `<li><button type="button" class="garminrow" onclick="chooseGarmin(${a.garminActivityId})" ${disabled?'disabled':''}>
    <small>${esc(whenText(a.start))}</small><b>${esc(a.name||'Garmin activity')}</b><span>${esc(facts.join(' · '))}</span></button></li>`;
}
/* Feature-004: the three choices in this order – "Manual" (CMD-01, then VIEW-05), "Upload Garmin file" (CMD-05) and
   "Choose from Garmin list" (CMD-03). Without consent to health data only "Manual" marks the workout as completed. */
function showPick(){
  const p=PICK;if(!p)return;
  let h=`<h3 id="dialog-title">Complete workout</h3>`;
  if(p.error)h+=`<div class="notice" role="alert"><p>${esc(p.error)}</p>${p.code==='CONNECT_GARMIN_AGAIN'||p.code==='HEALTH_DATA_CONSENT_REQUIRED'?SETTINGS_BUTTON:''}</div>`;
  h+=`<h2>Manual</h2><p class="hint">${paused()?'Marks the workout as completed. Duration, distance and the activity need your consent to health data.':'Enter duration, distance, effort and feel yourself.'}</p>
    <button class="donebtn" type="button" onclick="completeWithout()" ${p.saving?'disabled':''}>Complete manually</button>`;
  if(paused()){
    h+=`<div class="notice"><p>Uploading a Garmin file and choosing from the Garmin list are paused until you give your consent to health data.</p>${SETTINGS_BUTTON}</div>`;
  }else{
    h+=`<h2>Upload Garmin file</h2><form id="file-form" onsubmit="return uploadFile(event)" novalidate>
      <label class="field">Activity file<small>A FIT or TCX file from Garmin Connect or from the watch, at most 10 MB. GPS positions are not kept.</small>
        <input type="file" name="file" accept=".fit,.tcx,application/octet-stream,application/xml" ${p.saving?'disabled':''}></label>
      <label class="field">Effort<small>Optional – only if the file has none. 1 (very easy) to 10 (maximal)</small><select name="effort"><option value="">–</option>${[1,2,3,4,5,6,7,8,9,10].map(n=>`<option value="${n}">${n}</option>`).join('')}</select></label>
      <label class="field">Feel<small>Optional – only if the file has none</small><select name="feel"><option value="">–</option>${[0,25,50,75,100].map(n=>`<option value="${n}">${feelText(n)}</option>`).join('')}</select></label>
      <button class="donebtn" type="submit" ${p.saving?'disabled':''}>Upload and complete</button></form>
      <h2>Choose from Garmin list</h2>`;
    if(!p.list&&!p.failed)h+=`<p class="muted" aria-live="polite">Loading your Garmin activities…</p>`;
    else if(p.failed||p.list.status==='UNAVAILABLE'){
      h+=`<div class="notice"><h3>Garmin Connect could not be reached</h3><p>Try again, or use another choice.</p>
        <button type="button" class="navbtn wide" onclick="loadGarminList()">Try again</button></div>`;
    }
    else if(p.list.status==='CONNECT_GARMIN_AGAIN'){
      h+=`<div class="notice"><h3>Connect Garmin again</h3><p>Garmin Connect is not connected, or Garmin rejected the key. Connect it in Athlete settings under Profile, or use another choice.</p>${SETTINGS_BUTTON}</div>`;
    }
    else if(!p.list.activities.length)h+=`<p class="hint">No runs from the last 7 days that have not been chosen.</p>`;
    else h+=`<p class="hint">Your runs from Garmin Connect from the last 7 days, newest first.</p><ul class="glist">${p.list.activities.map(a=>garminRowHTML(a,p.saving)).join('')}</ul>`;
  }
  h+=`<button class="navbtn wide" type="button" onclick="closePick()" ${p.saving?'disabled':''}>Cancel</button>`;
  showDialog(h);
}
/* CMD-05 "Complete with activity file": the file is sent as multipart; the server reads it and keeps only AGG-05 */
async function uploadFile(e){
  e.preventDefault();
  const p=PICK;if(!p||p.saving)return false;
  const f=e.target, file=f.elements.file.files[0];
  if(!file){p.error='Choose a FIT or TCX file.';showPick();return false}
  if(file.size>10*1024*1024){p.error='The file is larger than 10 MB.';showPick();return false}
  const body=new FormData();body.append('file',file);
  if(f.elements.effort.value)body.append('effort',f.elements.effort.value);
  if(f.elements.feel.value)body.append('feel',f.elements.feel.value);
  p.saving=true;p.error='';p.code='';showPick();
  try{
    const res=await fetch(`/api/training-plans/${enc(PLAN.id)}/workouts/${enc(p.id)}/complete-with-activity-file`,
      {method:'POST',headers:{'X-XSRF-TOKEN':cookie('XSRF-TOKEN'),'Accept':'application/json'},body,credentials:'same-origin'});
    if(res.status===401){location.href='/login';return false}
    if(!res.ok){let j={};try{j=await res.json()}catch(x){}throw Object.assign(new Error('HTTP '+res.status),{status:res.status,detail:j.detail,code:j.code})}
    delete ERRORS[p.id];
    PICK=null;closeDialog();
    await refresh(true);
    awaitFeedback(p.id);
  }catch(x){
    if(PICK!==p)return false;
    p.saving=false;p.error=x.detail&&[400,409,413].includes(x.status)?x.detail:x.status===413?'The file is larger than 10 MB.':SAVE_ERROR;p.code=x.code||'';showPick();
  }
  return false;
}
function closePick(){PICK=null;closeDialog()}
/* CMD-03: the Garmin activity is fetched from Garmin Connect and stored as the Completed activity (EVT-04). If the server
   rejects it, the reason is shown in the dialog, and the list is fetched again. */
async function chooseGarmin(gid){
  const p=PICK;if(!p||p.saving)return;
  p.saving=true;p.error='';p.code='';showPick();
  try{
    await command(p.id,'complete-with-garmin-activity?date='+iso(todayDate()),{garminActivityId:gid});
    delete ERRORS[p.id];
    PICK=null;closeDialog();
    await refresh(true);
    awaitFeedback(p.id);
  }catch(x){
    if(PICK!==p)return;
    p.saving=false;p.error=x.detail&&[400,409,503].includes(x.status)?x.detail:SAVE_ERROR;p.code=x.code||'';
    if(x.status===409||x.status===400)loadGarminList();else showPick();
  }
}
/* CMD-01: without a Garmin activity, e.g. when the watch was not used. VIEW-05 then lets the athlete enter Duration and Distance. */
async function completeWithout(){
  const p=PICK;if(!p||p.saving)return;
  PICK=null;closeDialog();
  await toggleDone(p.id);
}

/* VIEW-04 "Completed activity": all information from Garmin Connect (AGG-03). Fields Garmin does not have are empty and not shown. */
const FEEL=[[0,'Very weak'],[25,'Weak'],[50,'Normal'],[75,'Strong'],[100,'Very strong']];
function feelText(v){return FEEL.reduce((b,f)=>Math.abs(f[0]-v)<Math.abs(b[0]-v)?f:b)[1]}
function garminActivityHTML(a){
  const facts=[
    [a.distance!=null?km(a.distance):null,'distance'],
    [a.duration!=null?fmtDuration(a.duration):null,'duration'],
    [a.movingTime!=null?fmtDuration(a.movingTime):null,'moving time'],
    [a.averagePace!=null?fmtPace(a.averagePace):null,'average pace /km'],
    [a.averageHr,'average HR'],
    [a.maxHr,'max HR'],
    [a.cadence,'cadence (spm)'],
    [a.trainingLoad,'training load'],
    [a.aerobicEffect,'aerobic effect'],
    [a.anaerobicEffect,'anaerobic effect'],
    [a.effort!=null?a.effort+'/10':null,'effort'],
    [a.feel!=null?feelText(a.feel):null,'feel'],
    [a.compliance!=null?a.compliance+' %':null,'compliance'],
    [a.ltHr,'LT HR'],
    [a.ltPace!=null?fmtPace(a.ltPace):null,'LT pace /km'],
  ].filter(f=>f[0]!=null);
  const sub=[a.activityType,whenText(a.start),a.workoutName?'Workout: '+a.workoutName:null].filter(Boolean);
  let h=`<h2>Completed activity</h2><div class="card">
    <p style="margin:0"><b>${esc(a.name||'Garmin activity')}</b></p>${sub.length?`<p class="muted" style="margin:.1rem 0 0">${esc(sub.join(' · '))}</p>`:''}
    <div class="actmeta" style="margin-top:.8rem">${facts.map(([v,l])=>`<div><b>${esc(v)}</b><span>${esc(l)}</span></div>`).join('')}</div></div>`;
  if(a.intervals&&a.intervals.length){
    const c=v=>v==null?'–':esc(v);
    h+=`<h2>Intervals</h2><div class="card tablewrap"><table><thead><tr><th>Interval</th><th>Count</th><th>Distance</th><th>Duration</th><th>Pace /km</th><th>HR</th><th>Max HR</th></tr></thead><tbody>
      ${a.intervals.map(i=>`<tr><td><b>${esc((KIND[i.kind]||[i.kind])[0])}</b></td><td class="n">${c(i.count)}</td><td class="n">${i.distance!=null?km(i.distance):'–'}</td>
        <td class="n">${i.duration!=null?fmtDuration(i.duration):'–'}</td><td class="n">${i.averagePace!=null?fmtPace(i.averagePace):'–'}</td><td class="n">${c(i.averageHr)}</td><td class="n">${c(i.maxHr)}</td></tr>`).join('')}
      </tbody></table></div>`;
  }
  return h+`<p class="hint">From Garmin Connect.</p>`;
}

/* VIEW-04 "Completed activity" from an activity file (AGG-05): the summary, the periods against their planned steps,
   a chart of HR and pace, and running dynamics when the file has them */
function fileActivityHTML(s,a,fromGarmin){
  const facts=[
    [km(a.distance),'distance'],[fmtDuration(a.duration),'duration'],
    [a.movingTime!=null?fmtDuration(a.movingTime):null,'moving time'],[a.averagePace!=null?fmtPace(a.averagePace):null,'average pace /km'],
    [a.averageHr,'average HR'],[a.maxHr,'max HR'],[a.cadence,'cadence (spm)'],
    [a.elevationGain!=null?a.elevationGain+' m':null,'ascent'],[a.aerobicEffect,'aerobic effect'],[a.anaerobicEffect,'anaerobic effect'],
    [a.effort!=null?a.effort+'/10':null,'effort'],[a.feel!=null?feelText(a.feel):null,'feel'],
  ].filter(f=>f[0]!=null);
  const run=parseDate(s.date), start=localDateTime(a.start);
  const other=start&&iso(start)!==iso(run)?` · Run on ${dayName(start)} ${dLong(start)}`:'';
  let h=fromGarmin?`<h2>Periods</h2>`:`<h2>Completed activity</h2><div class="card">
    <p style="margin:0"><b>Activity file (${esc(a.fileType)})</b></p><p class="muted" style="margin:.1rem 0 0">${esc(whenText(a.start)+other)}${a.device?' · '+esc(a.device):''}</p>
    <div class="actmeta" style="margin-top:.8rem">${facts.map(([v,l])=>`<div><b>${esc(v)}</b><span>${esc(l)}</span></div>`).join('')}</div></div>
    <h2>Periods</h2>`;
  const checks=Object.fromEntries((s.periodChecks||[]).map(c=>[c.period,c]));
  const mark=ok=>ok==null?'':ok?' <span class="ok" title="On target">✓</span>':' <span class="off" title="Not on target">✗</span>';
  const c=v=>v==null?'–':esc(v);
  h+=`<div class="card tablewrap"><table><thead><tr><th>Period</th><th>Step</th><th>Duration</th><th>Distance</th><th>Pace /km</th><th>HR</th><th>Max HR</th><th>Cadence</th></tr></thead><tbody>
    ${a.periods.map((p,i)=>{const k=checks['P'+(i+1)]||{};return `<tr><td><b>P${i+1}</b></td><td>${esc(k.step||(p.kind?(KIND[p.kind]||[p.kind])[0]:['First third','Middle third','Last third'][i]||''))}</td>
      <td class="n">${fmtDuration(p.duration)}</td><td class="n">${km(p.distance/1000)}</td><td class="n">${p.averagePace!=null?fmtPace(p.averagePace):'–'}${mark(k.paceOnTarget)}</td>
      <td class="n">${c(p.averageHr)}${mark(k.hrOnTarget)}</td><td class="n">${c(p.maxHr)}</td><td class="n">${c(p.cadence)}</td></tr>`}).join('')}
    </tbody></table></div>`;
  if(a.samples&&a.samples.length>2)h+=`<h2>Heart rate and pace</h2><div class="card">${sampleChartSVG(a.samples)}</div>`;
  if(a.periods.some(p=>p.strideLength!=null||p.groundContactTime!=null)){
    h+=`<h2>Running dynamics</h2><div class="card tablewrap"><table><thead><tr><th>Period</th><th>Stride (m)</th><th>Ground contact (ms)</th><th>Balance (% left)</th><th>Vertical osc. (cm)</th><th>Vertical ratio (%)</th></tr></thead><tbody>
      ${a.periods.map((p,i)=>`<tr><td><b>P${i+1}</b></td><td class="n">${c(p.strideLength)}</td><td class="n">${c(p.groundContactTime)}</td><td class="n">${c(p.groundContactBalance)}</td><td class="n">${c(p.verticalOscillation)}</td><td class="n">${c(p.verticalRatio)}</td></tr>`).join('')}
      </tbody></table></div>`;
  }
  return h+(fromGarmin?'':`<p class="hint">From the activity file. The file itself and its GPS positions are not kept.</p>`);
}
/* HR (line) and pace (line, faster up) over time from the samples every 10 seconds */
function sampleChartSVG(samples){
  const W=320,H=120,P=4, t1=samples[samples.length-1].offset||1;
  const hr=samples.filter(x=>x.hr!=null), pace=samples.filter(x=>x.pace!=null&&x.pace<900);
  const line=(pts,val,lo,hi,inv)=>pts.map((x,i)=>`${i?'L':'M'}${(P+x.offset/t1*(W-2*P)).toFixed(1)} ${(P+(inv?(val(x)-lo):(hi-val(x)))/((hi-lo)||1)*(H-2*P)).toFixed(1)}`).join(' ');
  let h=`<svg viewBox="0 0 ${W} ${H}" class="samplechart" role="img" aria-label="Heart rate and pace over time">`;
  if(hr.length){const lo=Math.min(...hr.map(x=>x.hr)),hi=Math.max(...hr.map(x=>x.hr));h+=`<path d="${line(hr,x=>x.hr,lo,hi,false)}" fill="none" stroke="var(--speed)" stroke-width="1.5"/>`}
  if(pace.length){const lo=Math.min(...pace.map(x=>x.pace)),hi=Math.max(...pace.map(x=>x.pace));h+=`<path d="${line(pace,x=>x.pace,lo,hi,true)}" fill="none" stroke="var(--thr)" stroke-width="1.5"/>`}
  return h+`</svg><p class="hint" style="margin:.3rem 0 0"><span style="color:var(--speed)">━</span> HR · <span style="color:var(--thr)">━</span> pace (faster is up) · ${fmtDuration(t1)}</p>`;
}

/* ============ Statistics: VIEW-01 "Statistics" (Feature-011 "View athlete statistics") ============ */
let STATS=null;            // StatisticsView from GET /api/statistics; null before it is loaded or without a training plan
let STATS_ERROR=false, STATS_LOADING=false, STATS_NONE=false;

async function loadStats(){
  if(STATS_LOADING)return;
  STATS_LOADING=true;
  const before=JSON.stringify(STATS), failedBefore=STATS_ERROR, noneBefore=STATS_NONE;
  try{STATS=await api('GET','/api/statistics?date='+iso(todayDate()));STATS_NONE=!STATS;STATS_ERROR=false}
  catch(e){if(!STATS)STATS_ERROR=true}
  STATS_LOADING=false;
  if(statsShown()&&(JSON.stringify(STATS)!==before||STATS_ERROR!==failedBefore||STATS_NONE!==noneBefore))render(true);
}
function retryStats(){STATS_ERROR=false;render(true);loadStats()}

const km1=v=>v==null?'–':(Math.round(+v*10)/10).toLocaleString('en-GB');
const pct=v=>v==null?'–':v+' %';
/* The weeks' markings, as in the tab "Plan" */
function weekMarks(w){const m=[];if(w.deload)m.push('Deload');if(w.testRace)m.push('Test race');if(w.race)m.push('Race week');return m}

/* A bar chart with one or two series per week. series: [{key,label,cls}] with the values in each week; stacked=true stacks
   them (the training load), otherwise they stand side by side (planned and run km). A week's hit target is the whole column. */
function barChartSVG(id,weeks,series,opts){
  /* Drawn at the width it is shown in, so the axis text keeps its size on a phone (.wrap, padding and the chart's border) */
  const W=Math.max(300,Math.min(720,document.documentElement.clientWidth)-46),H=220,L=36,R=8,T=12,B=40;
  const val=(w,s)=>w[s.key]==null?null:+w[s.key];
  const total=w=>opts.stacked?series.reduce((a,s)=>a+(val(w,s)||0),0):Math.max(...series.map(s=>val(w,s)||0));
  const max=Math.max(1,...weeks.map(total));
  const step=[1,2,5,10,20,25,50,100,200,250,500,1000].find(s=>max/s<=4)||Math.ceil(max/4);
  const top=Math.ceil(max/step)*step, y=v=>T+(H-T-B)*(1-v/top), cw=(W-L-R)/weeks.length;
  const n=opts.stacked?1:series.length, gap=2, bw=Math.min(28,(cw*0.7-gap*(n-1))/n);
  /* A bar with a rounded data end (4px) anchored to the baseline */
  const bar=(x,y0,y1,cls,round)=>{const h=y0-y1;if(h<=0)return '';const r=round?Math.min(4,h,bw/2):0;
    return `<path class="${cls}" d="M${x},${y0}V${y1+r}${r?`Q${x},${y1} ${x+r},${y1}`:''}H${x+bw-r}${r?`Q${x+bw},${y1} ${x+bw},${y1+r}`:''}V${y0}Z"/>`};
  let g='';
  for(let v=0;v<=top;v+=step)g+=`<line class="grid" x1="${L}" x2="${W-R}" y1="${y(v)}" y2="${y(v)}"/><text class="axis" x="${L-6}" y="${y(v)+4}" text-anchor="end">${v}</text>`;
  weeks.forEach((w,i)=>{
    const cx=L+cw*i+cw/2, x0=cx-(n*bw+gap*(n-1))/2;
    if(w.number===STATS.currentWeek)g+=`<rect class="now" x="${L+cw*i}" y="${T}" width="${cw}" height="${H-T-B}"/>`;
    if(opts.stacked){
      let acc=0;const vis=series.filter(s=>val(w,s));
      vis.forEach((s,k)=>{const v=val(w,s);const y0=y(acc)-(k?gap:0), y1=y(acc+v);g+=bar(x0,y0,y1,s.cls,k===vis.length-1);acc+=v});
    }else series.forEach((s,k)=>{const v=val(w,s);if(v!=null)g+=bar(x0+k*(bw+gap),y(0),y(v),s.cls,true)});
    const marks=weekMarks(w).map(m=>m[0]).join(' ');
    g+=`<text class="axis${w.number===STATS.currentWeek?' strong':''}" x="${cx}" y="${H-B+16}" text-anchor="middle">${w.number}</text>`;
    if(marks)g+=`<text class="axis" x="${cx}" y="${H-B+31}" text-anchor="middle">${marks}</text>`;
    g+=`<rect class="hit" x="${L+cw*i}" y="${T}" width="${cw}" height="${H-T}" data-i="${i}" tabindex="0"
      onpointerenter="chartTip('${id}',${i},event)" onpointerdown="chartTip('${id}',${i},event)" onfocus="chartTip('${id}',${i},event)" onpointerleave="chartTip('${id}')" onblur="chartTip('${id}')"/>`;
  });
  g+=`<line class="base" x1="${L}" x2="${W-R}" y1="${y(0)}" y2="${y(0)}"/>`;
  const legend=series.length>1?`<ul class="legend">${series.map(s=>`<li><i class="${s.cls}"></i>${esc(s.label)}</li>`).join('')}</ul>`:'';
  return `${legend}<div class="chart" id="${id}"><svg viewBox="0 0 ${W} ${H}" role="img" aria-label="${esc(opts.label)}">${g}</svg><div class="tip" hidden></div></div>
    <p class="hint">Week numbers along the bottom. D = deload, T = test race, R = race week; the shaded column is the current week.</p>`;
}
/* The hover layer: the week's values next to the column */
const CHART_TIPS={};
function chartTip(id,i,ev){
  const c=$(id);if(!c)return;const tip=c.querySelector('.tip');
  if(i==null){tip.hidden=true;return}
  tip.innerHTML=CHART_TIPS[id](STATS.weeks[i]);tip.hidden=false;
  const r=c.getBoundingClientRect(), hit=c.querySelectorAll('.hit')[i].getBoundingClientRect();
  const left=Math.min(Math.max(hit.left-r.left+hit.width/2-tip.offsetWidth/2,0),r.width-tip.offsetWidth);
  tip.style.left=left+'px';tip.style.top='0px';
}
CHART_TIPS['km-chart']=w=>`<b>Week ${w.number}</b>${weekMarks(w).map(m=>` · ${m}`).join('')}<br>Planned ${km1(w.plannedKm)} km<br>Run ${w.runKm==null?'–':km1(w.runKm)+' km'}`;
CHART_TIPS['load-chart']=w=>`<b>Week ${w.number}</b>${weekMarks(w).map(m=>` · ${m}`).join('')}<br>Garmin ${w.garminLoad??'–'}<br>Estimated ${w.estimatedLoad??'–'}`;

function statsHTML(){
  const head=meta=>`<header class="hero"><div class="wrap"><p class="kicker">Running Coach</p><h1>Statistics</h1>${meta||''}</div></header>`;
  if(STATS_NONE)return head()+`<div class="wrap"><div class="notice"><h3>No statistics yet</h3><p>Statistics are shown when there is a training plan.</p></div></div>`;
  if(!STATS){
    return head()+`<div class="wrap">${STATS_ERROR
      ?`<div class="notice" role="alert"><h3>The statistics could not be loaded.</h3><button class="donebtn" onclick="retryStats()">Try again</button></div>`
      :'<p class="muted" style="margin-top:2rem">Loading…</p>'}</div>`;
  }
  const s=STATS, c=s.compliance, l=s.trainingLoad;
  if(s.healthDataPaused)return head()+`<div class="wrap">${pausedNoticeHTML()||'<div class="notice"><h3>Health features are paused</h3></div>'}
    <h2>Planned km per week</h2><div class="card tablewrap"><table><thead><tr><th>Week</th><th>Planned km</th></tr></thead><tbody>
    ${s.weeks.map(w=>`<tr><td>Week ${w.number}</td><td class="n">${w.plannedKm!=null?esc(w.plannedKm):'–'}</td></tr>`).join('')}</tbody></table></div></div>`;
  const meta=`<div class="meta">
    <div><b>${pct(c.workouts.percent)}</b><span>workouts · ${c.workouts.completed} of ${c.workouts.planned}</span></div>
    <div><b>${pct(c.distancePercent)}</b><span>distance · ${km1(c.runKm)} of ${km1(c.plannedKm)} km</span></div>
    <div><b>${pct(c.qualityWorkouts.percent)}</b><span>quality workouts · ${c.qualityWorkouts.completed} of ${c.qualityWorkouts.planned}</span></div></div>`;
  let h=head(meta)+`<div class="wrap">`;
  h+=`<h2>Plan compliance</h2><p class="muted">The workouts of the training plan up to and including today. Recovery runs are optional and not counted.</p>`;
  if(c.withoutDistance)h+=`<p class="hint">${c.withoutDistance} completed ${c.withoutDistance===1?'workout has':'workouts have'} no distance and ${c.withoutDistance===1?'counts':'count'} with the planned distance.</p>`;
  h+=`<h2>Planned and run km per week</h2>`+barChartSVG('km-chart',s.weeks,
    [{key:'plannedKm',label:'Planned km',cls:'s1'},{key:'runKm',label:'Run km',cls:'s2'}],{label:'Planned and run km per week'});
  h+=`<h2>Weekly training load</h2>`;
  if(l.warning)h+=`<div class="notice warn" role="alert"><h3>⚠ Early signs of overload</h3><p>The training load of the last 7 days (${l.last7Days}) is more than 1.3 times the average of the last 28 days (${l.average28Days} per 7 days). Cut recovery runs first, then Sunday volume. Quality workouts are protected.</p></div>`;
  h+=`<p class="muted">Last 7 days: <b>${l.last7Days}</b> · average per 7 days over the last 28 days: <b>${l.average28Days}</b>.</p>`;
  h+=barChartSVG('load-chart',s.weeks,
    [{key:'garminLoad',label:'Training load from Garmin',cls:'s3'},{key:'estimatedLoad',label:'Estimated load',cls:'s4'}],{label:'Training load per week',stacked:true});
  if(l.estimatedWorkouts)h+=`<p class="hint">${l.estimatedWorkouts} completed ${l.estimatedWorkouts===1?'workout has':'workouts have'} no training load from Garmin; the load is estimated from the duration and the workout type.</p>`;
  h+=`<details class="card tablewrap" style="margin-top:1rem"><summary>Show as table</summary><table><thead><tr><th>Week</th><th>Planned km</th><th>Run km</th><th>Garmin load</th><th>Estimated load</th></tr></thead><tbody>
    ${s.weeks.map(w=>`<tr><td><b>${w.number}</b>${weekMarks(w).length?`<small>${esc(weekMarks(w).join(', '))}</small>`:''}</td><td class="n">${km1(w.plannedKm)}</td><td class="n">${w.runKm==null?'–':km1(w.runKm)}</td><td class="n">${w.garminLoad??'–'}</td><td class="n">${w.estimatedLoad??'–'}</td></tr>`).join('')}
    </tbody></table></details>`;
  return h+`</div>`;
}
const statsShown=()=>(location.hash||'#/')==='#/statistics';
function refreshStats(){if(statsShown()&&STATS)loadStats()}
/* The charts are drawn again at the new width */
let STATS_WIDTH=document.documentElement.clientWidth;
window.addEventListener('resize',()=>{const w=document.documentElement.clientWidth;if(statsShown()&&STATS&&w!==STATS_WIDTH){STATS_WIDTH=w;render(true)}});

/* ============ Feature-012 "Coach feedback on completed workout": VIEW-01 and VIEW-02 ============ */
const VERDICT={AS_PLANNED:'As planned',TOO_HARD:'Too hard',TOO_EASY:'Too easy',INCOMPLETE:'Incomplete'};
const BASIS={ACTIVITY_FILE:'Activity file',GARMIN_SUMMARY:'Garmin summary',ENTERED:'Entered by you'};
const STIMULUS={YES:'Yes',PARTLY:'Partly',NO:'No'};
const PACING={EVEN:'Even',NEGATIVE_SPLIT:'Negative split',FAST_START:'Fast start',FADED:'Faded',ERRATIC:'Uneven'};
const REP={ON_TARGET:'On target',TOO_FAST:'Too fast',TOO_SLOW:'Too slow',HR_TOO_HIGH:'HR too high',MISSING:'Missing'};
const RECOVERIES={ENOUGH:'Enough',TOO_SHORT:'Too short',TOO_FAST:'Too fast',NOT_ASSESSED:'Not assessed'};
const READY={YES:'Ready for the next quality workout',CAUTION:'Take care before the next quality workout',NO:'Not ready for the next quality workout'};
let COACHING={};   // workouts whose feedback is being written: id → true
/* VIEW-02 "Coach feedback": the latest feedback with its feedback model; VIEW-01 when there is none */
function coachFeedbackHTML(s){
  const f=s.coachFeedback;
  if(!f){
    return `<h2>Coach feedback</h2><div class="card">${COACHING[s.id]
      ?'<p class="muted" style="margin:0" aria-live="polite">The coach is assessing the workout…</p>'
      :`<p class="muted" style="margin-top:0">The coach assesses the workout against the plan when it is completed. If no feedback has come, ask for it.</p>
        <button class="navbtn wide" type="button" onclick="askFeedback('${esc(s.id)}')">Get coach feedback</button>`}</div>`;
  }
  const list=(t,items)=>items&&items.length?`<h3>${t}</h3><ul class="rules">${items.map(x=>`<li>${esc(x)}</li>`).join('')}</ul>`:'';
  const model=f.feedbackModel==='AI'?`Written with AI (${esc(f.aiModel||'')})`:`Written from templates${f.reason?` – ${esc(f.reason)}`:''}`;
  const q=f.quality, rf=f.runningForm, rec=f.recovery;
  const quality=q?`<h3>Quality session</h3><p style="margin:.2rem 0">Stimulus achieved: <b>${esc(STIMULUS[q.stimulusAchieved]||q.stimulusAchieved)}</b> · Pacing: <b>${esc(PACING[q.pacing]||q.pacing)}</b></p>
    ${q.repetitions&&q.repetitions.length?`<ul class="rules">${q.repetitions.map(r=>`<li><b>${esc(r.stepRef)}${r.periodRef?' ('+esc(r.periodRef)+')':''}</b>: ${esc(REP[r.assessment]||r.assessment)}${r.comment?' – '+esc(r.comment):''}</li>`).join('')}</ul>`:''}
    <p style="margin:.2rem 0">Recoveries: <b>${esc(RECOVERIES[q.recoveries]||q.recoveries)}</b>${q.recoveriesComment?' – '+esc(q.recoveriesComment):''}</p>${q.comment?`<p style="margin:.2rem 0">${esc(q.comment)}</p>`:''}`:'';
  const form=rf?`<h3>Running form</h3>${rf.observations&&rf.observations.length?`<ul class="rules">${rf.observations.map(x=>`<li>${esc(x)}</li>`).join('')}</ul>`:''}${rf.advice?`<p style="margin:.2rem 0">${esc(rf.advice)}</p>`:''}`:'';
  const recovery=rec?`<h3>Recovery</h3><p style="margin:.2rem 0"><b>${esc(READY[rec.readyForNextQuality]||rec.readyForNextQuality)}</b>. ${esc(rec.advice)}</p>`:'';
  return `<h2>Coach feedback</h2><div class="card coach v-${esc(f.verdict.toLowerCase())}">
    <p class="kicker" style="margin:0">${esc(VERDICT[f.verdict]||f.verdict)}</p>
    ${f.headline?`<p style="margin:.2rem 0 .2rem"><b>${esc(f.headline)}</b></p><p style="margin:0 0 .4rem">${esc(f.summary)}</p>`:`<p style="margin:.2rem 0 .4rem"><b>${esc(f.summary)}</b></p>`}
    ${f.verdictReason?`<p class="hint">Why the verdict: ${esc(f.verdictReason)}</p>`:''}
    ${list('Went well',f.wentWell)}${list('Adjust',f.adjust)}${quality}${form}${recovery}
    <h3>Next workouts</h3><p>${esc(f.nextWorkouts)}</p>
    <p class="hint">Based on: ${esc(BASIS[f.dataBasis]||f.dataBasis)}${f.notAssessed&&f.notAssessed.length?`. Not assessed: ${esc(f.notAssessed.join(', '))}`:''}. ${model}. ${esc(f.feedbackRules)}.</p></div>`;
}
/* CMD-01 "Assess workout" from VIEW-01 */
async function askFeedback(id){
  COACHING[id]=true;render(true);
  try{await coachFeedback(id);delete ERRORS[id]}catch(x){ERRORS[id]=x.code==='HEALTH_DATA_CONSENT_REQUIRED'?x.detail:'The coach feedback could not be written. Try again.'}
  delete COACHING[id];
  await refresh(true);
}
/* SVC-01 "Coach" writes the feedback in the background after a completion; the plan is fetched again until it is there */
function awaitFeedback(id){
  COACHING[id]=true;
  let tries=0;
  const poll=async()=>{
    await refresh(false);
    const s=findWorkout(id);
    if(!s||!s.completed||s.coachFeedback||++tries>=10){delete COACHING[id];render(true);return}
    setTimeout(poll,3000);
  };
  setTimeout(poll,2000);
}

/* ============ Rendering ============ */
const $=id=>document.getElementById(id);
const esc=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
function go(h){location.hash=h}
function tLabel(s){return s.totalTime!=null?s.totalTime+' min':(s.targetTime||'')}

/* Each activity step shows type, duration, pace and HR */
function stepHTML(st,num){
  if(st.repeat){
    return `<li class="step"><div class="num">${num}</div><div><div class="rep">
      <div class="rephead"><span>Repeat ${st.repeat}×${st.note?' – '+esc(st.note):''}</span></div>
      <ol class="steps">${(st.steps||[]).map(x=>stepHTML(x,'')).join('')}</ol></div></div></li>`;
  }
  const [label,cls]=KIND[st.kind]||[st.kind,'run'];
  const inner=`<div class="srow"><span class="stype k-${cls}"><i></i>${esc(label)}</span><span class="sdur">${esc(st.duration)}</span></div>
    <div class="stgt">Pace ${esc(st.pace)}${st.paceRange?` (${esc(st.paceRange)})`:''}</div>
    ${st.hr!=null?`<div class="stgt">HR ${esc(st.hr)}</div>`:''}${st.note?`<div class="snote">${esc(st.note)}</div>`:''}`;
  return num===''?`<li class="step"><div>${inner}</div></li>`:`<li class="step"><div class="num">${num}</div><div>${inner}</div></li>`;
}

/* VIEW-05 "Manual complete workout": the athlete enters Duration and Distance (CMD-04) */
function manualCompleteHTML(s){
  return `<h2>Completed activity</h2>
  <form class="card" onsubmit="return saveDetails(event,'${esc(s.id)}')" novalidate>
    <label class="field">Duration<small>h:mm:ss or mm:ss</small><input name="duration" inputmode="numeric" autocomplete="off" placeholder="45:30"></label>
    <label class="field">Distance<small>km</small><input name="distance" inputmode="decimal" autocomplete="off" placeholder="7.5"></label>
    <label class="field">Effort<small>Optional. How hard it felt, 1 (very easy) to 10 (maximal)</small><select name="effort"><option value="">–</option>${[1,2,3,4,5,6,7,8,9,10].map(n=>`<option value="${n}">${n}</option>`).join('')}</select></label>
    <label class="field">Feel<small>Optional. How you felt during the run</small><select name="feel"><option value="">–</option>${[0,25,50,75,100].map(n=>`<option value="${n}">${feelText(n)}</option>`).join('')}</select></label>
    <div class="notice formerror" role="alert" hidden></div>
    <button class="donebtn" type="submit">Save</button>
  </form>`;
}
/* VIEW-06 "Manually completed activity": the stored Completed activity (EVT-05) */
function completedActivityHTML(a){
  return `<h2>Completed activity</h2><div class="card actmeta">
    <div><b>${fmtDuration(a.duration)}</b><span>duration</span></div>
    <div><b>${esc(a.distance)} km</b><span>distance</span></div>
    ${a.effort!=null?`<div><b>${a.effort}/10</b><span>effort</span></div>`:''}
    ${a.feel!=null?`<div><b>${esc(feelText(a.feel))}</b><span>feel</span></div>`:''}</div>`;
}

/* The Workout filter */
function detailHTML(s,opts={}){
  const date=parseDate(s.date), wk=week(s.week);
  const chips=[TYPE[s.type]];if(s.level)chips.push(s.level);if(wk.deload)chips.push('Deload');
  let h=`<header class="hero" style="--c:${COL[s.type]}"><div class="bar"></div><div class="wrap">
    ${opts.back?`<button class="back" onclick="history.length>1?history.back():go('#/week/${s.week}')">‹ Week ${s.week}</button>`:''}
    <p class="kicker">${opts.kicker?esc(opts.kicker)+' – ':''}${DAYS[s.day]} ${dLong(date)} · Week ${s.week}</p>
    <h1>${esc(s.title)}</h1>
    <ul class="chips">${chips.map(c=>`<li>${esc(c)}</li>`).join('')}</ul>
    <div class="meta"><div><b>${esc(tLabel(s))}</b><span>${s.totalTime==null&&s.targetTime?'target time':'total time'}</span></div>
    <div><b>${esc(s.pace)}</b><span>pace</span></div>
    ${s.hr?`<div><b>${esc(s.hr)}</b><span>HR</span></div>`:''}
    <div><b>${s.activitySteps}</b><span>Activity steps</span></div></div>
  </div></header><div class="wrap">`;
  if(opts.notice)h+=opts.notice;
  h+=`<p class="muted" style="margin-top:1rem">${esc(s.summary)}</p>`;
  h+=`<h2>Purpose</h2><p>${esc(s.purpose)}</p>`;
  if(s.splits)h+=`<h2>${esc(s.splits.label)}</h2><div class="splits">${s.splits.rows.map(r=>`<div><b>${esc(r.time)}</b><span>${esc(r.distance)}</span></div>`).join('')}</div>`;
  h+=`<h2>Activity structure</h2><div class="card"><ol class="steps">${s.steps.map((x,i)=>stepHTML(x,x.number??i+1)).join('')}</ol></div>`;
  if(s.structureNote)h+=`<p class="muted" style="font-size:.88rem">${esc(s.structureNote)}</p>`;
  if(s.controlRules&&s.controlRules.length)h+=`<h2>Control</h2><ul class="rules">${s.controlRules.map(r=>`<li>${esc(r)}</li>`).join('')}</ul>`;
  /* The button is only shown for today's and earlier workouts */
  if(date<=todayDate()){
    h+=`<button class="donebtn ${s.completed?'is':''}" onclick="${s.completed?'toggleDone':'completeWorkout'}('${esc(s.id)}')">${s.completed?'✓ Completed':'Mark as completed'}</button>`;
    if(ERRORS[s.id])h+=`<div class="notice" role="alert"><p>${esc(ERRORS[s.id])}</p></div>`;
  }
  /* VIEW-04 after EVT-04 and EVT-06, VIEW-06 after EVT-05 and VIEW-05 after EVT-02; hidden while the health features are paused */
  if(s.completed&&PLAN.healthDataPaused)h+=`<div class="notice"><p>The completed activity and the coach feedback are hidden while the health features are paused.</p></div>`;
  else if(s.completed){
    h+=s.garminActivity?garminActivityHTML(s.garminActivity)+(s.fileActivity?fileActivityHTML(s,s.fileActivity,true):'')
      :s.fileActivity?fileActivityHTML(s,s.fileActivity,false):s.completedActivity?completedActivityHTML(s.completedActivity):manualCompleteHTML(s);
  }
  /* Feature-012: VIEW-02 after EVT-04/EVT-05/EVT-06, VIEW-01 without feedback (not before the manual details are entered) */
  if(s.completed&&!PLAN.healthDataPaused&&(s.garminActivity||s.fileActivity||s.completedActivity))h+=coachFeedbackHTML(s);
  h+=`</div>`;
  return h;
}

/* Feature-003: without a training plan, Today says what the athlete is missing before the engine can build it (Plan-rules.md) */
const MISSING_LINK={'primary goal':['#/goals','Goals'],'LT HR and LT pace':['#/profile','Profile'],'available days':['#/profile','Profile'],'weekly distance':['#/profile','Profile']};
function noPlanHTML(){
  return `<header class="hero"><div class="wrap"><p class="kicker">Today</p><h1>No training plan yet</h1></div></header><div class="wrap">
  ${pausedNoticeHTML()}<div class="notice"><h3>The training plan is built from your goal and your running profile.</h3>
  ${MISSING.length?`<p>Set these first:</p><ul class="rules">${MISSING.map(m=>`<li><a href="${MISSING_LINK[m]?.[0]||'#/profile'}">${esc(m[0].toUpperCase()+m.slice(1))}</a> (${esc(MISSING_LINK[m]?.[1]||'Profile')})</li>`).join('')}</ul>`
  :'<p>Everything is set. The training plan is being calculated.</p>'}</div></div>`;
}

/* The Week filter */
function weekHTML(wn){
  saveWeek(wn);
  const w=week(wn), today=iso(todayDate()), cw=PLAN.today.currentWeek;
  let h=`<header class="hero"><div class="wrap">
    <p class="kicker">Block ${w.block}: ${esc(w.blockName)}${w.role?` · ${ROLE[w.role]}`:''}</p>
    <h1>Week ${wn}${w.deload?' – deload':''}${w.race?' – race':''}</h1>
    <div class="meta"><div><b>~${esc(w.volume??'–')} km</b><span>week volume</span></div>
    <div><b>${Math.floor(w.runningTime/60)} h ${w.runningTime%60} m</b><span>running time excl. recovery runs</span></div>
    <div><b>${w.recoveryRuns}</b><span>recovery runs</span></div>
    <div><b>${w.completed}/${w.workouts}</b><span>completed</span></div></div>
  </div></header><div class="wrap">
  <div class="weekstrip">${PLAN.weeks.map(x=>`<button class="wk ${x.number===wn?'on':''} ${x.number===cw?'now':''} ${x.deload?'dl':''}" onclick="go('#/week/${x.number}')" aria-label="Week ${x.number}"${x.number===wn?' aria-current="true"':''}>${x.number}</button>`).join('')}</div>
  <div class="weeknav"><button class="navbtn" ${w.previousWeek?'':'disabled'} onclick="go('#/week/${w.previousWeek}')" aria-label="Previous week">‹</button>
    <div class="weektitle"><b>${dShort(parseDate(w.monday))} – ${dShort(parseDate(w.sunday))}</b><span>${esc(w.label||w.blockName)}</span></div>
    <button class="navbtn" ${w.nextWeek?'':'disabled'} onclick="go('#/week/${w.nextWeek}')" aria-label="Next week">›</button></div>
  <ul class="days">`;
  for(const day of w.days){
    const s=day.workout, date=parseDate(day.date), isT=day.date===today;
    if(!s){h+=`<li><div class="daycard rest ${isT?'today':''}"><div class="d"><b>${SD[day.day]}</b><span>${dShort(date)}</span></div><div><h3 class="muted" style="font-weight:500">Rest</h3></div><div></div></div></li>`;continue}
    h+=`<li><button class="daycard ${isT?'today':''}" style="--c:${COL[s.type]}" onclick="go('#/workout/${wn}/${day.day}')">
      <div class="d"><b>${SD[day.day]}</b><span>${dShort(date)}</span></div>
      <div><h3>${esc(s.title)}</h3><p class="sum">${esc(s.summary)}</p></div>
      <div class="t">${esc(tLabel(s))}${s.completed?'<small>✓ Done</small>':''}</div></button></li>`;
  }
  h+=`</ul>${PLAN.footnote?`<p class="muted" style="font-size:.85rem;margin-top:1rem">${esc(PLAN.footnote)}</p>`:''}${qualityHTML(wn)}</div>`;
  return h;
}

/* Feature-003: the quality report (Plan-rules.md, R-110 to R-114) – the plan checked against the training paradigm */
const ROLE={RUN_IN:'run-in',LOAD_1:'load 1',LOAD_2:'load 2',LOAD_3:'load 3',DELOAD:'deload',RACE_WEEK:'race week'};
const STATUS={MET:'Met',NOT_MET:'Not met',NOT_MEASURED:'Not measured'};
function qualityHTML(wn){
  const q=PLAN.qualityReport;
  if(!q)return '';
  const req=q.checks.filter(c=>c.kind==='REQUIREMENT'), goals=q.checks.filter(c=>c.kind==='GOAL');
  const met=list=>list.filter(c=>c.status==='MET').length;
  const failed=req.filter(c=>c.status==='NOT_MET');
  const inWeek=q.intensity.find(x=>x.week===wn);
  const repairs=q.repairs.filter(r=>r.startsWith(`Week ${wn}:`)||r.startsWith(`Week ${wn},`));
  const row=c=>`<tr class="${c.status==='NOT_MET'?'qbad':''}"><td><b>${esc(c.id)}</b></td><td>${esc(c.title)}${c.reason&&c.status!=='MET'?`<small>${esc(c.reason)}</small>`:''}</td><td>${STATUS[c.status]}${c.weeks.length?`<small>Weeks ${c.weeks.join(', ')}</small>`:''}</td></tr>`;
  return `<details class="card quality"${failed.length?' open':''}><summary><b>Quality report</b> · requirements ${met(req)}/${req.length} met · goals ${met(goals)}/${goals.length} met</summary>
  ${failed.length?`<p class="qbad">The plan breaks ${failed.length} requirement${failed.length>1?'s':''} of the training paradigm and was saved with a warning.</p>`:''}
  ${inWeek?`<h3>Week ${wn}: km per zone</h3><p class="muted">${inWeek.zones.map(z=>`${esc(z.zone?(ZONE[z.zone]?.[0]||z.zone):'No zone')} ${esc(z.km)} km`).join(' · ')} – ${inWeek.belowLt1Percent} % below LT1</p>`:''}
  ${repairs.length?`<h3>Week ${wn}: repairs</h3><ul class="rules">${repairs.map(r=>`<li>${esc(r)}</li>`).join('')}</ul>`:''}
  <h3>Requirements</h3><div class="tablewrap"><table class="qtable"><tbody>${req.map(row).join('')}</tbody></table></div>
  <h3>Goals</h3><div class="tablewrap"><table class="qtable"><tbody>${goals.map(row).join('')}</tbody></table></div>
  ${q.notes.length?`<h3>Notes</h3><ul class="rules">${q.notes.map(n=>`<li>${esc(n)}</li>`).join('')}</ul>`:''}
  </details>`;
}

/* The Today filter: the server decides what is shown on the date (TodayFilter) */
function todayHTML(){
  const t=todayDate(), td=PLAN.today, label=`${dayName(t)} ${dLong(t)}`;
  /* Feature-007: VIEW-01 "Race result" is shown from the day after a race until the result has been recorded */
  const prompt=pausedNoticeHTML()+`<div id="race-prompt">${racePromptHTML()}</div>`;
  if(td.filter==='WORKOUT')return detailHTML(workoutAt(td.week,td.day),{kicker:'Today',notice:prompt});
  if(td.filter==='COMPLETED'){
    const e=PLAN.closingMessage;
    return `<header class="hero"><div class="wrap"><p class="kicker">${esc(label)}</p><h1>Training plan completed</h1></div></header>
      <div class="wrap">${prompt}${e?`<div class="notice"><h3>${esc(e.title)}</h3><p>${esc(e.text)}</p></div>`:''}</div>`;
  }
  const before=td.filter==='BEFORE_START', start=parseDate(PLAN.start);
  const notice=`<div class="notice"><h3>${esc(label)}: ${before?'before start':'rest'}</h3>${before?`<p class="muted">The training plan starts ${dayName(start)} ${dLong(start)}.</p>`:''}</div>`;
  return detailHTML(workoutAt(td.week,td.day),{kicker:'Next workout',notice:prompt+notice});
}

/* ============ Profile: VIEW-01 "Athlete running profile" (Feature-002) ============ */
const WEEKDAYS=['MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY'];
/* Training focus with the names from CMD-03 */
const FOCUS={RECOVERY:'Recovery',EASY_RUN:'Easy run',SPEED:'Speed',THRESHOLD_TEMPO:'Threshold/tempo',LONG_RUN:'Long run'};
/* The names of the zones from the rule in Feature-002 and descriptions after "Used for" in Athlete-zones.md */
const ZONE={
  RECOVERY:['Recovery','Recovery runs, jog recoveries and the start of the warm-up.'],
  EASY_LONG:['Easy/long','Easy runs, long runs and Sunday volume.'],
  GREY_ZONE:['Grey zone','Not a target zone. Avoid it for longer periods on long runs.'],
  LT1_CEILING:['LT1 ceiling','Upper limit for aerobic work – keep long runs below it.'],
  GREY_ZONE_STEADY:['Grey zone (steady)','Not a target zone.'],
  SUB_THRESHOLD:['Sub-threshold','Rebuilding, the first weeks of a block, after a break or illness.'],
  THRESHOLD:['Threshold','Standard threshold workouts (5′ and 8′).'],
  SHORT_THRESHOLD_PIECES:['Short threshold pieces (2′)','2′ pieces in the pyramid. HR does not reach LT HR.'],
  OVER_LT2:['Over LT2','Intervals (200/300 m, 10-20-30) – run on pace, not HR.'],
};
/* The commands in the order Save performs them, with the names from the model */
const PROFILE_COMMANDS=[
  {key:'lt',name:'Set LT HR and LT Pace',path:'set-lt-hr-and-lt-pace'},
  {key:'distance',name:'Set current weekly distance',path:'set-current-weekly-distance'},
  {key:'days',name:'Set available days',path:'set-available-days'},
];

let PROFILE=null;        // AthleteRunningProfileView from GET /api/athlete-running-profile
let CURRENT_USER=null;   // Feature-010: CurrentUser from GET /api/current-user; the admin sees the link to "Users"
let PROFILE_ERROR=false, PROFILE_LOADING=false, SAVING=false;
let BASE=null, DRAFT=null; // the form as stored (BASE) and as the athlete has edited it (DRAFT)

function fmtPace(s){return Math.floor(s/60)+':'+String(s%60).padStart(2,'0')}
function parsePace(t){const m=t.trim().match(/^(\d{1,2}):([0-5]\d)$/);return m?(+m[1])*60+(+m[2]):null}
function parseNum(t){t=t.trim().replace(',','.');return /^-?\d+(\.\d+)?$/.test(t)?+t:null}
function hrText(r){return r.from==null?'<'+(r.to+1):r.to==null?'>'+(r.from-1):r.from+'–'+r.to}
function paceText(p){
  if(!p)return '–';
  if(p.fastest==null)return fmtPace(p.slowest)+' or faster';
  if(p.slowest==null)return fmtPace(p.fastest)+' or slower';
  return fmtPace(p.fastest)+'–'+fmtPace(p.slowest);
}
function pctText(p){return !p?'–':p.from==null?'<'+p.to+' %':p.to==null?'>'+p.from+' %':p.from+'–'+p.to+' %'}
const zoneName=k=>ZONE[k]?ZONE[k][0]:k;

/* The form fields from the stored profile. Max HR is empty when the default max HR is used. */
function formOf(p){
  const days={};for(const d of WEEKDAYS)days[d]={focus:'',secondary:false};
  for(const a of p.availableDays||[])days[a.day]={focus:a.focus,secondary:a.secondarySession};
  return {ltUnknown:p.ltEstimated, ltHr:p.ltHr!=null?String(p.ltHr):'', ltPace:p.ltPace!=null?fmtPace(p.ltPace):'',
    maxHr:p.maxHrDefault||p.maxHr==null?'':String(p.maxHr), weeklyDistance:p.weeklyDistance!=null?String(p.weeklyDistance):'', days};
}
function daysBody(f){return WEEKDAYS.filter(d=>f.days[d].focus).map(d=>({day:d,focus:f.days[d].focus,secondarySession:f.days[d].secondary}))}
/* Which commands have changed data: Save performs only those (VIEW-01) */
function changes(){
  if(!DRAFT||!BASE)return {lt:false,distance:false,days:false};
  const d=DRAFT,b=BASE,t=s=>s.trim();
  return {
    lt:d.ltUnknown!==b.ltUnknown||t(d.maxHr)!==b.maxHr||(!d.ltUnknown&&(t(d.ltHr)!==b.ltHr||t(d.ltPace)!==b.ltPace)),
    distance:t(d.weeklyDistance).replace(',','.')!==b.weeklyDistance,
    days:JSON.stringify(daysBody(d))!==JSON.stringify(daysBody(b)),
  };
}
function hasChanges(){const c=changes();return c.lt||c.distance||c.days}

async function loadProfile(){
  if(PROFILE_LOADING)return;
  PROFILE_LOADING=true;
  const before=JSON.stringify(PROFILE), failedBefore=PROFILE_ERROR, adminBefore=!!CURRENT_USER?.admin;
  try{
    PROFILE=await api('GET','/api/athlete-running-profile');PROFILE_ERROR=false;
    if(!CURRENT_USER)CURRENT_USER=await api('GET','/api/current-user').catch(()=>null);
    /* DRAFT and BASE are separate copies, so the athlete's edits do not also change BASE */
    const keep=hasChanges();BASE=formOf(PROFILE);if(!keep)DRAFT=formOf(PROFILE);
  }catch(e){if(!PROFILE)PROFILE_ERROR=true}
  PROFILE_LOADING=false;
  /* Rendered again only when something has changed, so the athlete's cursor stays in the field */
  const changed=JSON.stringify(PROFILE)!==before||PROFILE_ERROR!==failedBefore||!!CURRENT_USER?.admin!==adminBefore;
  if(profileShown()&&!SAVING&&changed)render(true);
}
function retryProfile(){PROFILE_ERROR=false;render(true);loadProfile()}

/* The athlete's edits are kept in DRAFT; the screen is not rendered again, so focus and cursor stay where they are */
function onProfileInput(el){
  const n=el.name;
  if(n==='ltUnknown')DRAFT.ltUnknown=el.checked;
  else if(n.startsWith('focus-')){const d=n.slice(6);DRAFT.days[d].focus=el.value;if(!el.value)DRAFT.days[d].secondary=false}
  else if(n.startsWith('secondary-'))DRAFT.days[n.slice(10)].secondary=el.checked;
  else DRAFT[n]=el.value;
  const f=$('profile');
  f.elements.ltHr.disabled=f.elements.ltPace.disabled=DRAFT.ltUnknown;
  $('lt-estimate').hidden=!DRAFT.ltUnknown;
  for(const d of WEEKDAYS){const c=f.elements['secondary-'+d];c.disabled=!DRAFT.days[d].focus;c.checked=DRAFT.days[d].secondary}
  $('profile-save').disabled=SAVING||!hasChanges();
}

/* The commands' bodies for the changed data. A field that cannot be read as a number or m:ss stops Save;
   the rules for the values (whole beats, max HR above LT HR, consecutive days …) are enforced by the server. */
function profileBodies(){
  const c=changes(), d=DRAFT, body={};
  if(c.lt){
    const maxHr=d.maxHr.trim()===''?null:parseNum(d.maxHr);
    if(d.maxHr.trim()!==''&&maxHr==null)throw new Error('Max HR must be a whole number greater than 0.');
    if(d.ltUnknown)body.lt={ltUnknown:true,maxHr};
    else{
      const ltHr=parseNum(d.ltHr);if(ltHr==null)throw new Error('LT HR must be a whole number greater than 0.');
      const ltPace=parsePace(d.ltPace);if(ltPace==null)throw new Error('Enter LT pace as m:ss per km.');
      body.lt={ltHr,ltPace,maxHr};
    }
  }
  if(c.distance){
    const w=parseNum(d.weeklyDistance);if(w==null)throw new Error('Weekly distance must be a number of km, 0 or more.');
    body.distance={weeklyDistance:w};
  }
  if(c.days)body.days={days:daysBody(d)};
  return body;
}

/* Save: performs the changed commands one at a time, shows in a dialog what is being updated, and finally a
   message about the changes. A rejected command keeps the athlete's edits, so they can be corrected and saved again. */
async function saveProfile(e){
  e.preventDefault();
  if(SAVING)return false;
  const err=$('profile-error');
  let body;
  try{body=profileBodies()}catch(x){err.textContent=x.message;err.hidden=false;return false}
  err.hidden=true;
  const steps=PROFILE_COMMANDS.filter(c=>body[c.key]).map(c=>({...c,status:'pending'}));
  if(!steps.length)return false;
  SAVING=true;$('profile-save').disabled=true;
  for(const s of steps){
    s.status='active';showProgress(steps);
    try{await api('POST','/api/athlete-running-profile/'+s.path,body[s.key]);s.status='ok'}
    catch(x){s.status='failed';s.reason=x.status===400&&x.detail?x.detail:SAVE_ERROR}
  }
  let fresh=null;
  try{PROFILE=await api('GET','/api/athlete-running-profile');PROFILE_ERROR=false;fresh=formOf(PROFILE)}catch(x){}
  if(fresh){
    for(const s of steps)if(s.status==='ok'){
      if(s.key==='lt')for(const k of ['ltUnknown','ltHr','ltPace','maxHr'])DRAFT[k]=fresh[k];
      if(s.key==='distance')DRAFT.weeklyDistance=fresh.weeklyDistance;
      if(s.key==='days')DRAFT.days=structuredClone(fresh.days);
    }
    BASE=fresh;
  }
  SAVING=false;
  render(true);
  showSummary(steps,!!fresh);
  if(steps.some(s=>s.status==='ok'))reloadPlan();
  return false;
}

function showDialog(html){const d=$('dialog');d.innerHTML=html;if(!d.open)d.showModal()}
function closeDialog(){$('dialog').close()}
/* The dialog during Save: what is being updated */
function showProgress(steps){
  const mark={pending:'',active:'…',ok:'✓',failed:'✗'};
  showDialog(`<h3 id="dialog-title">Saving…</h3><ul class="dlist" aria-live="polite">${steps.map(s=>
    `<li><span class="st ${s.status}">${mark[s.status]}</span><span>${esc(s.name)}</span></li>`).join('')}</ul>`);
}
/* The message after Save: the stored Events with brief information about the changes */
function showSummary(steps,fresh){
  const p=PROFILE, lines=[];
  for(const s of steps){
    if(s.status==='failed'){lines.push(['✗',s.name,'Not saved. '+s.reason]);continue}
    if(!fresh){lines.push(['✓',s.name,'']);continue}
    if(s.key==='lt'){
      lines.push(['✓','LT updated',`LT HR ${p.ltHr} · LT pace ${fmtPace(p.ltPace)}/km${p.ltEstimated?' (estimated)':''} · max HR ${p.maxHr}${p.maxHrDefault?' (default)':''}`]);
      const z=k=>p.zones.find(x=>x.zone===k);
      if(z('EASY_LONG')&&z('THRESHOLD'))lines.push(['✓','Athlete zones calculated',`Easy/long ${hrText(z('EASY_LONG').hr)} · Threshold ${hrText(z('THRESHOLD').hr)}`]);
    }
    if(s.key==='distance')lines.push(['✓','Weekly distance set',`${p.weeklyDistance} km`]);
    if(s.key==='days'){
      const a=p.availableDays||[];
      lines.push(['✓','Available days set',a.length?a.map(x=>`${SD[WEEKDAYS.indexOf(x.day)]} ${FOCUS[x.focus]}${x.secondarySession?' + secondary session':''}`).join(' · '):'None']);
    }
  }
  showResult(steps,lines,steps.some(s=>s.status==='ok')?'The training plan is being calculated.':'');
}
/* The message after Save: [mark, Event, information] per line and optionally a note below the list */
function showResult(steps,lines,note,title){
  const ok=steps.every(s=>s.status==='ok');
  showDialog(`<h3 id="dialog-title">${esc(title||(ok?'Saved':'Not all changes were saved'))}</h3>
    <ul class="dlist" role="status">${lines.map(([m,t,x])=>`<li><span class="st ${m==='✓'?'ok':'failed'}">${m}</span><span><b>${esc(t)}</b>${x?`<span class="muted">${esc(x)}</span>`:''}</span></li>`).join('')}</ul>
    ${note?`<p>${esc(note)}</p>`:''}
    <button class="donebtn" type="button" onclick="closeDialog()">OK</button>`);
  $('dialog').querySelector('button').focus();
}

function profileHTML(){
  const head=`<header class="hero"><div class="wrap"><p class="kicker">Running Coach</p><h1>Athlete running profile</h1>`;
  if(!PROFILE){
    return head+`</div></header><div class="wrap">${PROFILE_ERROR
      ?`<div class="notice" role="alert"><h3>The running profile could not be loaded.</h3><button class="donebtn" onclick="retryProfile()">Try again</button></div>`
      :'<p class="muted" style="margin-top:2rem">Loading…</p>'}</div>`;
  }
  const p=PROFILE, d=DRAFT, est=p.ltEstimated?' (estimated)':'';
  let h=head+`<div class="meta">
    ${p.ltHr!=null?`<div><b>${p.ltHr}</b><span>LT HR${est}</span></div><div><b>${fmtPace(p.ltPace)}</b><span>LT pace /km${est}</span></div>`:''}
    ${p.maxHr!=null?`<div><b>${p.maxHr}</b><span>max HR${p.maxHrDefault?' (default)':''}</span></div>`:''}
    ${p.weeklyDistance!=null?`<div><b>${esc(p.weeklyDistance)} km</b><span>weekly distance${p.weeklyDistanceSource==='CALCULATED'?' (calculated)':''}</span></div>`:''}
  </div></div></header><div class="wrap">
  ${p.healthDataPaused?`<div class="notice"><h3>Health features are paused</h3><p>LT, max HR and the zones are hidden and cannot be changed until you give your consent to health data.</p></div>`:''}
  <button type="button" class="navbtn wide" onclick="go('#/settings')">Athlete settings: health data, Garmin Connect, coach feedback ›</button>
  ${CURRENT_USER?.admin?`<button type="button" class="navbtn wide" onclick="location.href='/admin/users'">Users: reset password ›</button>
    <button type="button" class="navbtn wide" onclick="go('#/admin/ai')">AI settings: OpenAI API key ›</button>`:''}
  <form id="profile" onsubmit="return saveProfile(event)" novalidate>
  <h2>LT HR and LT pace</h2>
  <p class="muted">Your zones and the pace and HR of your workouts follow your current form, not your target form. LT is changed after races, never from threshold workouts.</p>
  <div class="card">
    <label class="check"><input type="checkbox" name="ltUnknown" ${d.ltUnknown?'checked':''} onchange="onProfileInput(this)">I don't know my LT HR and LT pace</label>
    <p class="hint" id="lt-estimate" ${d.ltUnknown?'':'hidden'}>LT HR is estimated as 89 % of max HR, and LT pace is set to 6:00/km.</p>
    <label class="field">LT HR<small>Beats per minute</small><input name="ltHr" inputmode="numeric" autocomplete="off" value="${esc(d.ltHr)}" ${d.ltUnknown?'disabled':''} oninput="onProfileInput(this)"></label>
    <label class="field">LT pace<small>m:ss per km</small><input name="ltPace" autocomplete="off" placeholder="4:30" value="${esc(d.ltPace)}" ${d.ltUnknown?'disabled':''} oninput="onProfileInput(this)"></label>
    <label class="field">Max HR<small>Optional. Gives the upper limit of HR zone Z5. Without it, the default max HR (208 − 0.7 × age) is used.</small><input name="maxHr" inputmode="numeric" autocomplete="off" placeholder="${p.maxHrDefault&&p.maxHr!=null?esc(p.maxHr):''}" value="${esc(d.maxHr)}" oninput="onProfileInput(this)"></label>
  </div>
  <h2>Current weekly distance</h2>
  <p class="muted">The training plan starts at a volume you can handle.</p>
  <div class="card"><label class="field">Weekly distance<small>km</small><input name="weeklyDistance" inputmode="decimal" autocomplete="off" value="${esc(d.weeklyDistance)}" oninput="onProfileInput(this)"></label>
    <p class="hint">${!p.weeklyDistanceSource?'Enter what you run per week now. Once you have completed workouts in 2 complete weeks, it is calculated from them.':p.weeklyDistanceSource==='CALCULATED'
      ?'Calculated from the run km of your completed workouts in the latest complete weeks (recovery runs not counted). You can enter another value; it applies until there are 2 complete weeks after it.'
      :'Entered by you. It is calculated from your completed workouts once there are 2 complete weeks with completed workouts after it.'}</p></div>
  <h2>Available days</h2>
  <p class="muted">Mark the days you can train and the training focus of each day, so the training plan fits your week. Speed and Threshold/tempo are never on consecutive days.</p>
  <div class="card"><ul class="avdays">${WEEKDAYS.map((w,i)=>{const x=d.days[w];return `<li>
    <label class="day" for="focus-${w}">${DAYS[i]}</label>
    <select id="focus-${w}" name="focus-${w}" onchange="onProfileInput(this)" aria-label="Training focus ${DAYS[i]}">
      <option value="">Not available</option>${Object.entries(FOCUS).map(([k,v])=>`<option value="${k}" ${x.focus===k?'selected':''}>${v}</option>`).join('')}
    </select>
    <label class="check"><input type="checkbox" name="secondary-${w}" ${x.secondary?'checked':''} ${x.focus?'':'disabled'} onchange="onProfileInput(this)">Secondary session</label></li>`}).join('')}
  </ul><p class="hint">The secondary session is a recovery run in the recovery zone, at most one per day.</p></div>
  <div class="notice formerror" id="profile-error" role="alert" hidden></div>
  <button class="donebtn" id="profile-save" type="submit" ${SAVING||!hasChanges()?'disabled':''}>Save</button>
  </form>`;
  h+=`<h2>Zones</h2>
  <p class="muted">Calculated from LT HR and LT pace every time LT is updated. The zones cannot be edited.</p>`;
  if(p.zones.length){
    h+=`<div class="card tablewrap"><table class="zones"><thead><tr><th>Zone</th><th>% of LT HR</th><th>HR</th><th>Pace /km</th></tr></thead><tbody>
    ${p.zones.map(z=>`<tr><td><b>${esc(zoneName(z.zone))}</b><small>${esc(ZONE[z.zone]?ZONE[z.zone][1]:'')}</small></td>
      <td class="n">${pctText(z.ltHrPercent)}</td><td class="n">${z.hr?hrText(z.hr):'–'}</td><td class="n">${paceText(z.pace)}</td></tr>`).join('')}
    </tbody></table></div>
    <h2>HR zones</h2>
    <p class="muted">Set from the zones. Z5 goes up to max HR.</p>
    <div class="card tablewrap"><table><thead><tr><th>HR zone</th><th>HR</th><th>Zones</th></tr></thead><tbody>
    ${p.hrZones.map(g=>`<tr><td><b>${esc(g.zone)}</b></td><td class="n">${hrText(g.hr)}</td><td>${g.zones.map(z=>esc(zoneName(z))).join(' + ')}</td></tr>`).join('')}
    </tbody></table></div>`;
  }
  /* Feature-013: the link to VIEW-01 "Privacy policy" at the bottom of the tab "Profile" (Feature-002) */
  return h+`<p class="muted" style="margin:2rem 0 1rem"><a href="/privacy">Privacy policy</a></p></div>`;
}

/* ============ Goals: VIEW-01 "Goals" (Feature-006) ============ */
/* The distances from CMD-01 and CMD-02. "Run longer" is only set by SVC-01 (CMD-04) when the primary goal is removed. */
const DIST={ONE_MILE:'One mile',FIVE_KM:'5 km',TEN_KM:'10 km',HALF_MARATHON:'Half marathon',MARATHON:'Marathon',DISTANCE_IN_KM:'Distance in km',RUN_LONGER:'Run longer'};
const GOAL_DISTANCES=['ONE_MILE','FIVE_KM','TEN_KM','HALF_MARATHON','MARATHON','DISTANCE_IN_KM'];
const TEST_RACE_DISTANCES=['ONE_MILE','FIVE_KM','TEN_KM','HALF_MARATHON'];
const RACE_KM={ONE_MILE:1.609344,FIVE_KM:5,TEN_KM:10,HALF_MARATHON:21.0975,MARATHON:42.195};
/* A distance in km is a whole number of km from 1 to 100, ultra races included (Feature-006, Training-Race.md) */
const wholeKm=v=>Number.isInteger(v)&&v>=1&&v<=100;
/* The commands with the names from the model */
const GOAL_COMMANDS={
  remove:{name:'Remove primary goal',path:'remove-primary-goal'},
  goal:{name:'Set primary goal',path:'set-primary-goal'},
  races:{name:'Plan test races',path:'plan-test-races'},
  start:{name:'Set plan start',path:'set-plan-start'},
};
const MIN_DAYS=28, LAST_WEEKS_DAYS=56;

let GOALS=null;            // GoalsView from GET /api/goals
let GOALS_ERROR=false, GOALS_LOADING=false, GOALS_SAVING=false;
let GBASE=null, GDRAFT=null; // the form as stored (GBASE) and as the athlete has edited it (GDRAFT) – separate copies
let RACE_ID=0;             // id for the test race rows in the form

function longDate(s){const x=parseDate(s);return `${dayName(x)} ${dLong(x)} ${x.getFullYear()}`}
function shortDate(s){const x=parseDate(s);return `${dShort(x)} ${x.getFullYear()}`}
function daysBetween(a,b){const x=parseDate(a),y=parseDate(b);return Math.round((Date.UTC(y.getFullYear(),y.getMonth(),y.getDate())-Date.UTC(x.getFullYear(),x.getMonth(),x.getDate()))/864e5)}
function addDays(s,n){const x=parseDate(s);x.setDate(x.getDate()+n);return iso(x)}
/* "4 weeks" or "4 weeks 3 days" */
function weeksText(days){
  const w=Math.floor(days/7),d=days%7,n=(k,u)=>k+' '+u+(k===1?'':'s');
  return w&&d?n(w,'week')+' '+n(d,'day'):w?n(w,'week'):n(d,'day');
}
function goalName(distance,km){return distance==='DISTANCE_IN_KM'&&km!=null&&km!==''?(+km)+' km':DIST[distance]}
const byDate=(a,b)=>a.date<b.date?-1:a.date>b.date?1:0;
const lastRace=list=>list.filter(r=>r.date).slice().sort(byDate).pop();

/* The form fields from the stored Goal. Each test race gets its own id, so the rows can be edited and removed. */
function goalFormOf(g){
  const p=g.primaryGoal;
  return {remove:false, planStart:g.planStart, distance:p?p.distance:'', km:p&&p.distanceInKm!=null?String(+p.distanceInKm):'', date:p?p.date:'',
    targetTime:p&&p.targetTime!=null?fmtDuration(p.targetTime):'', races:g.testRaces.map(r=>({id:++RACE_ID,distance:r.distance,date:r.date}))};
}
const racesBody=f=>f.races.map(r=>({distance:r.distance,date:r.date})).sort((a,b)=>byDate(a,b)||(a.distance<b.distance?-1:a.distance>b.distance?1:0));
/* Which commands have changed data: Save performs only those (VIEW-01) */
function goalChanges(){
  if(!GDRAFT||!GBASE)return {remove:false,goal:false,races:false,start:false};
  const d=GDRAFT,b=GBASE,t=s=>s.trim(),km=s=>{const v=parseNum(s);return v==null?t(s):String(v)};
  return {
    remove:d.remove,
    goal:!d.remove&&(d.distance!==b.distance||d.date!==b.date||t(d.targetTime)!==b.targetTime||(d.distance==='DISTANCE_IN_KM'&&km(d.km)!==b.km)),
    races:JSON.stringify(racesBody(d))!==JSON.stringify(racesBody(b)),
    start:d.planStart!==b.planStart,
  };
}
function goalHasChanges(){const c=goalChanges();return c.remove||c.goal||c.races||c.start}
/* CMD-05: Plan start is a Monday on or after today. The first Monday that can be chosen: */
function firstMonday(){const t=todayDate(),n=(8-t.getDay())%7;return addDays(iso(t),n)}
const validStart=s=>!!s&&parseDate(s).getDay()===1&&s>=iso(todayDate());
/* Plan start as it will be after Save: the draft's, if it is a valid Monday, otherwise the stored one */
const draftStart=()=>validStart(GDRAFT.planStart)?GDRAFT.planStart:GOALS.planStart;
/* The primary goal as it will be after Save: {distance, km, date} or null */
function draftGoal(){
  const d=GDRAFT,p=GOALS.primaryGoal;
  if(d.remove&&p)return {distance:'RUN_LONGER',km:null,date:p.date};
  if(!d.distance)return null;
  return {distance:d.distance,km:d.distance==='DISTANCE_IN_KM'?parseNum(d.km):(RACE_KM[d.distance]??null),date:d.date||null};
}

/* The reasons are the same as the server's (ManageGoalsService) */
const GOAL_MSG={
  choose:'Choose the distance of the primary goal: One mile, 5 km, 10 km, Half marathon, Marathon or a distance in km.',
  km:'Distance in km is required and must be a whole number of km from 1 to 100.',
  date:'Enter the date of the primary goal.',
  target:'Enter the target time as h:mm:ss or mm:ss.',
  raceDistance:'A test race is One mile, 5 km, 10 km or Half marathon.',
  raceDate:'Each test race must have a date.',
  noGoal:'Set a primary goal before planning test races.',
  start:'Enter the date of Plan start.',
};
const planStartNotMonday=ps=>`Plan start, ${longDate(ps)}, must be a Monday on or after today, because the plan is built in weeks from Monday.`;
const planStartTooLate=(ps,date)=>`The plan is shorter than 4 weeks: Plan start, ${longDate(ps)}, must be at least 28 days before the primary goal on ${longDate(date)}, so on ${longDate(addDays(date,-MIN_DAYS))} or earlier. Move the primary goal first.`;
const raceText=r=>`${DIST[r.distance]} on ${longDate(r.date)}`;
function beforeText(from,to){const n=daysBetween(from,to);return n>0?`only ${n} days before`:'not before'}
const planTooShort=ps=>`The plan is shorter than 4 weeks: the primary goal must be at least 28 days after Plan start, ${longDate(ps)}, so on ${longDate(addDays(ps,MIN_DAYS))} or later.`;
const lastRaceTooClose=(r,date)=>`The last test race, ${raceText(r)}, is ${beforeText(r.date,date)} the primary goal on ${longDate(date)}. There must be at least 28 days from the last test race to the primary goal. Move or remove the test race first.`;
const beforePlanStart=(r,ps)=>`The test race ${raceText(r)} is before Plan start, ${longDate(ps)}. A test race must be on or after Plan start.`;
function racesTooClose(a,b){
  const n=daysBetween(a.date,b.date);
  return `The test races ${raceText(a)} and ${raceText(b)} ${n===0?'are on the same day':`are only ${n} days apart`}. There must be at least 28 days between two test races.`;
}
const raceTooCloseToGoal=(r,date)=>`The test race ${raceText(r)} is ${beforeText(r.date,date)} the primary goal on ${longDate(date)}. There must be at least 28 days from the last test race to the primary goal.`;
const longerInLastWeeks=(r,g)=>`The test race ${raceText(r)} is longer than the primary goal, ${goalName(g.distance,g.km)}, and only ${daysBetween(r.date,g.date)} days before it. A test race can be longer than the primary goal only if it is more than 8 weeks (56 days) before the goal. In the last 8 weeks it is the goal distance or shorter, so it also works as race-specific training.`;

/* The rules from Feature-006 applied to the draft, so dates that break them are shown with the reason before the athlete
   saves. The server enforces the rules when the commands are performed. */
function goalReasons(){
  const d=GDRAFT,c=goalChanges(),ps=draftStart(),out={goal:'',races:{},note:'',start:''};
  if(c.start){
    if(!d.planStart)out.start=GOAL_MSG.start;
    else if(!validStart(d.planStart))out.start=planStartNotMonday(d.planStart);
    else{const g=draftGoal();if(!c.goal&&g&&g.date&&daysBetween(ps,g.date)<MIN_DAYS)out.start=planStartTooLate(ps,g.date)}
  }
  if(c.goal){
    if(!GOAL_DISTANCES.includes(d.distance))out.goal=GOAL_MSG.choose;
    else if(d.distance==='DISTANCE_IN_KM'&&!wholeKm(parseNum(d.km)))out.goal=GOAL_MSG.km;
    else if(!d.date)out.goal=GOAL_MSG.date;
    else if(d.targetTime.trim()&&!parseDuration(d.targetTime))out.goal=GOAL_MSG.target;
    else if(daysBetween(ps,d.date)<MIN_DAYS)out.goal=planTooShort(ps);
    else if(!c.races){const last=lastRace(GBASE.races);if(last&&daysBetween(last.date,d.date)<MIN_DAYS)out.goal=lastRaceTooClose(last,d.date)}
  }
  const put=(r,m)=>{if(!out.races[r.id])out.races[r.id]=m};
  const valid=[];
  for(const r of d.races){
    if(!TEST_RACE_DISTANCES.includes(r.distance))put(r,GOAL_MSG.raceDistance);
    else if(!r.date)put(r,GOAL_MSG.raceDate);
    else valid.push(r);
  }
  const g=draftGoal();
  if(d.races.length&&!g){out.note=GOAL_MSG.noGoal;return out}
  const sorted=valid.slice().sort(byDate);
  for(const r of sorted)if(r.date<ps)put(r,beforePlanStart(r,ps));
  for(let i=1;i<sorted.length;i++)if(daysBetween(sorted[i-1].date,sorted[i].date)<MIN_DAYS)put(sorted[i],racesTooClose(sorted[i-1],sorted[i]));
  if(g&&g.date&&sorted.length){
    const last=sorted[sorted.length-1];
    /* If only the goal's date has been edited, the reason is shown at the goal (CMD-01) */
    if(daysBetween(last.date,g.date)<MIN_DAYS&&!(c.goal&&!c.races))put(last,raceTooCloseToGoal(last,g.date));
    if(g.km!=null)for(const r of sorted)if(RACE_KM[r.distance]>g.km&&daysBetween(r.date,g.date)<=LAST_WEEKS_DAYS)put(r,longerInLastWeeks(r,g));
  }
  return out;
}

async function loadGoals(){
  if(GOALS_LOADING)return;
  GOALS_LOADING=true;
  const before=JSON.stringify(GOALS), failedBefore=GOALS_ERROR;
  try{
    GOALS=await api('GET','/api/goals');GOALS_ERROR=false;
    /* GDRAFT and GBASE are separate copies, so the athlete's edits do not also change GBASE */
    const keep=goalHasChanges();GBASE=goalFormOf(GOALS);if(!keep)GDRAFT=goalFormOf(GOALS);
  }catch(e){if(!GOALS)GOALS_ERROR=true}
  GOALS_LOADING=false;
  const changed=JSON.stringify(GOALS)!==before||GOALS_ERROR!==failedBefore;
  if(goalsShown()&&!GOALS_SAVING&&changed)render(true);
}
function retryGoals(){GOALS_ERROR=false;render(true);loadGoals()}

/* The athlete's edits are kept in GDRAFT; only the parts of the screen that depend on them are rendered again, so focus stays */
function onGoalInput(el){
  const n=el.name, d=GDRAFT, race=id=>d.races.find(r=>r.id===+id);
  if(n.startsWith('race-distance-'))race(n.slice(14)).distance=el.value;
  else if(n.startsWith('race-date-'))race(n.slice(10)).date=el.value;
  else d[n]=el.value;
  updateGoalsForm();
}
function setReason(el,m){if(el){el.textContent=m||'';el.hidden=!m}}
function updateGoalsForm(){
  const f=$('goals');if(!f||!GDRAFT)return;
  const d=GDRAFT, r=goalReasons();
  if(!d.remove){
    const runLonger=d.distance==='RUN_LONGER';
    $('goal-km').hidden=d.distance!=='DISTANCE_IN_KM';
    f.elements.date.disabled=f.elements.targetTime.disabled=runLonger;
    $('goal-runlonger').hidden=!runLonger;
    const pr=predictedHTML();$('goal-predicted').innerHTML=pr;$('goal-predicted').hidden=!pr;
    setReason($('goal-reason'),r.goal);
    const ps=draftStart();f.elements.date.min=addDays(ps,MIN_DAYS);$('goal-date-hint').textContent=`On ${longDate(addDays(ps,MIN_DAYS))} or later: at least 28 days after Plan start.`;
  }
  setReason($('start-reason'),r.start);
  for(const el of document.querySelectorAll('#races input[type=date]'))el.min=draftStart();
  for(const x of d.races)setReason($('race-reason-'+x.id),r.races[x.id]);
  setReason($('races-note'),r.note);
  $('races-empty').hidden=d.races.length>0;
  $('race-add').disabled=!draftGoal();
  $('goals-overview').innerHTML=overviewHTML();
  $('goals-save').disabled=GOALS_SAVING||!goalHasChanges();
}
const raceRowHTML=r=>`<li id="race-${r.id}">
  <select name="race-distance-${r.id}" aria-label="Test race distance" onchange="onGoalInput(this)">${r.distance?'':'<option value="" selected>Distance</option>'}${TEST_RACE_DISTANCES.map(k=>`<option value="${k}" ${r.distance===k?'selected':''}>${DIST[k]}</option>`).join('')}</select>
  <input type="date" name="race-date-${r.id}" aria-label="Test race date" min="${draftStart()}" value="${esc(r.date)}" oninput="onGoalInput(this)">
  <button type="button" class="navbtn" aria-label="Remove test race" onclick="removeRace(${r.id})">×</button>
  <p class="reason" id="race-reason-${r.id}" role="alert" hidden></p></li>`;
/* CMD-02 adds, moves and removes test races: the rows are edited in the draft and saved together */
function addRace(){
  const r={id:++RACE_ID,distance:'',date:''};
  GDRAFT.races.push(r);
  $('races').insertAdjacentHTML('beforeend',raceRowHTML(r));
  updateGoalsForm();
  document.getElementsByName('race-distance-'+r.id)[0].focus();
}
function removeRace(id){
  GDRAFT.races=GDRAFT.races.filter(r=>r.id!==id);
  const li=$('race-'+id);if(li)li.remove();
  updateGoalsForm();
  $('race-add').focus();
}
/* CMD-03 is performed on Save, like the other commands */
function removeGoal(){GDRAFT.remove=true;render(true);const b=$('goal-keep');if(b)b.focus()}
function keepGoal(){GDRAFT.remove=false;render(true)}

/* The predicted time from the current LT pace (B12) next to the target time */
function predictedHTML(){
  const g=GOALS, d=GDRAFT;
  if(d.distance==='RUN_LONGER'||!d.distance)return '';
  if(g.ltPace==null)return 'There is no predicted time, because your running profile has no LT pace.';
  let t=g.predictedTimes[d.distance];
  if(d.distance==='DISTANCE_IN_KM'){
    const p=g.primaryGoal, km=parseNum(d.km);
    if(!(km>0))return '';
    if(!p||p.distance!=='DISTANCE_IN_KM'||km!==p.distanceInKm)return 'The predicted time for a distance in km is shown when the goal is saved.';
    t=p.predictedTime;
  }
  return t==null?'':`Predicted time from your current LT pace (${fmtPace(g.ltPace)}/km): <b>${fmtDuration(t)}</b>`;
}

/* The test races in date order with the weeks between them and to the primary goal, from the draft */
function overviewHTML(){
  const g=draftGoal(), ps=draftStart();
  const items=GDRAFT.races.filter(r=>TEST_RACE_DISTANCES.includes(r.distance)&&r.date).map(r=>({label:'Test race: '+DIST[r.distance],date:r.date}));
  if(g&&g.date)items.push({label:'Primary goal: '+goalName(g.distance,g.km),date:g.date,goal:true});
  items.sort((a,b)=>byDate(a,b)||(a.goal?1:b.goal?-1:0));
  const card=(day,label,sum,t,c)=>{const x=parseDate(day);
    return `<li><div class="daycard goalcard${c?'':' rest'}"${c?` style="--c:${c}"`:''}><div class="d"><b>${SD[(x.getDay()+6)%7]}</b><span>${dShort(x)}</span></div>
      <div><h3>${esc(label)}</h3><p class="sum">${esc(sum)}</p></div><div class="t">${esc(t)}</div></div></li>`};
  const week=s=>{const n=daysBetween(ps,s);return n<0?'Before start':'Week '+(Math.floor(n/7)+1)};
  let h=`<ul class="days goalplan">`+card(ps,'Plan start',longDate(ps)+(GOALS.planStartSaved||goalChanges().start?'':' – the Monday after the goal is first set'),'Week 1','');
  items.forEach((it,i)=>{
    if(i){const n=daysBetween(items[i-1].date,it.date);h+=`<li class="gap">${n>0?weeksText(n):'Same day'}</li>`}
    h+=card(it.date,it.label,longDate(it.date),week(it.date),'var(--test)');
  });
  h+=`</ul>`;
  if(g&&g.date&&daysBetween(ps,g.date)>=0)h+=`<p class="muted">The plan is ${Math.floor(daysBetween(ps,g.date)/7)+1} weeks: from ${longDate(ps)} to ${longDate(g.date)}.</p>`;
  else if(!g)h+=`<p class="muted">Set a primary goal to see the plan.</p>`;
  return h;
}

/* The commands' bodies for the changed data. A field that is missing or cannot be read stops Save; the rules for
   the dates are shown at the fields and enforced by the server. */
function goalBodies(){
  const c=goalChanges(), d=GDRAFT, body={};
  if(c.remove)body.remove=true;
  if(c.goal){
    if(!GOAL_DISTANCES.includes(d.distance))throw new Error(GOAL_MSG.choose);
    const goal={distance:d.distance};
    if(d.distance==='DISTANCE_IN_KM'){const km=parseNum(d.km);if(!wholeKm(km))throw new Error(GOAL_MSG.km);goal.distanceInKm=km}
    if(!d.date)throw new Error(GOAL_MSG.date);
    goal.date=d.date;
    if(d.targetTime.trim()){const t=parseDuration(d.targetTime);if(!t)throw new Error(GOAL_MSG.target);goal.targetTime=t}
    body.goal=goal;
  }
  if(c.races){
    for(const r of d.races){if(!r.distance)throw new Error(GOAL_MSG.raceDistance);if(!r.date)throw new Error(GOAL_MSG.raceDate)}
    body.races={testRaces:racesBody(d)};
  }
  if(c.start){if(!d.planStart)throw new Error(GOAL_MSG.start);body.start={planStart:d.planStart}}
  return body;
}
/* The order on Save: CMD-03 first. CMD-01 before CMD-02, unless the new goal is less than 28 days after a stored
   test race; then CMD-02 moves or removes the test race first (the rule for CMD-01). CMD-05 is performed first if Plan
   start moves earlier (or has not been saved), and last if it moves later, so each command is checked against data
   that already holds. */
function goalSteps(body){
  const keys=[], last=lastRace(GOALS.testRaces);
  const startFirst=body.start&&(!GOALS.planStartSaved||body.start.planStart<=GOALS.planStart);
  if(startFirst)keys.push('start');
  if(body.remove)keys.push('remove');
  const goalFirst=!body.goal||!body.races||!GOALS.primaryGoal||!last||daysBetween(last.date,body.goal.date)>=MIN_DAYS;
  if(body.goal&&goalFirst)keys.push('goal');
  if(body.races)keys.push('races');
  if(body.goal&&!goalFirst)keys.push('goal');
  if(body.start&&!startFirst)keys.push('start');
  return keys.map(k=>({key:k,...GOAL_COMMANDS[k],status:'pending'}));
}

/* Save: performs the changed commands one at a time, shows in a dialog what is being updated, and finally the stored
   Events and that the training plan is being calculated. A rejected command keeps the athlete's edits. */
async function saveGoals(e){
  e.preventDefault();
  if(GOALS_SAVING)return false;
  const err=$('goals-error');
  let body;
  try{body=goalBodies()}catch(x){err.textContent=x.message;err.hidden=false;return false}
  err.hidden=true;
  const steps=goalSteps(body);
  if(!steps.length)return false;
  const before=GOALS;
  GOALS_SAVING=true;$('goals-save').disabled=true;
  for(const s of steps){
    s.status='active';showProgress(steps);
    try{await api('POST','/api/goals/'+s.path,s.key==='remove'?undefined:body[s.key]);s.status='ok'}
    catch(x){s.status='failed';s.reason=x.status===400&&x.detail?x.detail:SAVE_ERROR}
  }
  let fresh=null;
  try{GOALS=await api('GET','/api/goals');GOALS_ERROR=false;fresh=goalFormOf(GOALS)}catch(x){}
  if(fresh){
    for(const s of steps)if(s.status==='ok'){
      if(s.key==='remove'||s.key==='goal'){GDRAFT.remove=false;for(const k of ['distance','km','date','targetTime'])GDRAFT[k]=fresh[k]}
      if(s.key==='races')GDRAFT.races=fresh.races.map(r=>({...r,id:++RACE_ID}));
      if(s.key==='start')GDRAFT.planStart=fresh.planStart;
    }
    GBASE=fresh;
  }
  GOALS_SAVING=false;
  render(true);
  showGoalsSummary(steps,before,!!fresh);
  if(steps.some(s=>s.status==='ok'))reloadPlan();
  return false;
}
/* The message after Save: the stored Events, and that the training plan is being calculated (VIEW-01) */
function showGoalsSummary(steps,before,fresh){
  const g=GOALS, p=g.primaryGoal, lines=[];
  for(const s of steps){
    if(s.status==='failed'){lines.push(['✗',s.name,'Not saved. '+s.reason]);continue}
    if(!fresh){lines.push(['✓',s.name,'']);continue}
    if(s.key==='remove'){
      const old=before.primaryGoal;
      lines.push(['✓','Primary goal removed',old?`${goalName(old.distance,old.distanceInKm)} on ${longDate(old.date)}`:'']);
      if(p&&p.distance==='RUN_LONGER')lines.push(['✓','Primary goal set',`Run longer on ${longDate(p.date)}`]);
    }
    if(s.key==='goal'&&p)lines.push(['✓','Primary goal set',`${goalName(p.distance,p.distanceInKm)} on ${longDate(p.date)}${p.targetTime!=null?' · target time '+fmtDuration(p.targetTime):''} · Plan start ${longDate(g.planStart)}`]);
    if(s.key==='start')lines.push(['✓','Plan start set',longDate(g.planStart)]);
    if(s.key==='races')lines.push(['✓','Test races planned',g.testRaces.length?g.testRaces.map(r=>`${DIST[r.distance]} on ${shortDate(r.date)}`).join(' · '):'None']);
  }
  showResult(steps,lines,steps.some(s=>s.status==='ok')?'The training plan is being calculated.':'');
}

function goalsHTML(){
  const head=(meta)=>`<header class="hero" style="--c:var(--test)"><div class="bar"></div><div class="wrap"><p class="kicker">Running Coach</p><h1>Goals</h1>${meta||''}</div></header>`;
  if(!GOALS){
    return head()+`<div class="wrap">${GOALS_ERROR
      ?`<div class="notice" role="alert"><h3>The goals could not be loaded.</h3><button class="donebtn" onclick="retryGoals()">Try again</button></div>`
      :'<p class="muted" style="margin-top:2rem">Loading…</p>'}</div>`;
  }
  const g=GOALS, p=g.primaryGoal, d=GDRAFT, ps=draftStart();
  const meta=p?`<div class="meta"><div><b>${esc(goalName(p.distance,p.distanceInKm))}</b><span>primary goal</span></div>
    <div><b>${shortDate(p.date)}</b><span>${dayName(parseDate(p.date))}</span></div>
    <div><b>${g.planWeeks}</b><span>weeks in the plan</span></div>
    ${p.targetTime!=null?`<div><b>${fmtDuration(p.targetTime)}</b><span>target time</span></div>`:''}
    ${p.predictedTime!=null?`<div><b>${fmtDuration(p.predictedTime)}</b><span>predicted time</span></div>`:''}</div>`
    :`<div class="meta"><div><b>–</b><span>no primary goal yet</span></div></div>`;
  let h=head(meta)+`<div class="wrap"><form id="goals" onsubmit="return saveGoals(event)" novalidate>
  <h2>Plan start</h2>
  <p class="muted">The Monday your training plan starts. Until you choose it, the plan starts the Monday after the goal is first set. The plan is at least 4 weeks.</p>
  <div class="card">
    <label class="field">Plan start<small>A Monday on or after today.</small><input type="date" name="planStart" min="${firstMonday()}" step="7" value="${esc(d.planStart)}" oninput="onGoalInput(this)"></label>
    <p class="reason" id="start-reason" role="alert" hidden></p>
  </div>
  <h2>Primary goal</h2>
  <p class="muted">Your training plan is built towards the primary goal.</p>`;
  if(d.remove){
    const old=goalName(p.distance,p.distanceInKm);
    h+=`<div class="card"><p><b>Run longer</b> on ${longDate(p.date)}</p>
      <p class="hint">${esc(old)} is removed when you save. "Run longer" becomes the primary goal: a goal without a race distance on the same date, so the timeframe is the same. The planned test races stay.</p>
      <button type="button" class="navbtn wide" id="goal-keep" onclick="keepGoal()">Keep ${esc(old)}</button></div>`;
  }else{
    const runLonger=d.distance==='RUN_LONGER';
    h+=`<div class="card">
    <label class="field">Distance<select name="distance" onchange="onGoalInput(this)">
      ${d.distance?'':'<option value="" selected>Choose a distance</option>'}
      ${GBASE.distance==='RUN_LONGER'?`<option value="RUN_LONGER" ${runLonger?'selected':''}>Run longer</option>`:''}
      ${GOAL_DISTANCES.map(k=>`<option value="${k}" ${d.distance===k?'selected':''}>${DIST[k]}</option>`).join('')}
    </select></label>
    <label class="field" id="goal-km" ${d.distance==='DISTANCE_IN_KM'?'':'hidden'}>Distance in km<small>Whole km from 1 to 100, ultra races included. The plan is built for this distance.</small><input name="km" inputmode="numeric" autocomplete="off" placeholder="12" value="${esc(d.km)}" oninput="onGoalInput(this)"></label>
    <label class="field">Date<small id="goal-date-hint">On ${longDate(addDays(ps,MIN_DAYS))} or later: at least 28 days after Plan start.</small><input type="date" name="date" min="${addDays(ps,MIN_DAYS)}" value="${esc(d.date)}" ${runLonger?'disabled':''} oninput="onGoalInput(this)"></label>
    <label class="field">Target time<small>Optional. h:mm:ss or mm:ss. Only shown next to the predicted time – paces always come from your current zones.</small><input name="targetTime" autocomplete="off" placeholder="21:00" value="${esc(d.targetTime)}" ${runLonger?'disabled':''} oninput="onGoalInput(this)"></label>
    <p class="hint" id="goal-predicted" hidden></p>
    <p class="hint" id="goal-runlonger" ${runLonger?'':'hidden'}>"Run longer" is a goal without a race distance. It keeps the date of the removed goal and cannot be removed. Choose a distance to set a new primary goal.</p>
    <p class="reason" id="goal-reason" role="alert" hidden></p>
    ${p&&p.distance!=='RUN_LONGER'?`<button type="button" class="navbtn wide" onclick="removeGoal()">Remove primary goal</button>`:''}
    </div>`;
  }
  h+=`<h2>Test races</h2>
  <p class="muted">Test races show your progress, and your LT can be updated from the results. A test race is One mile, 5 km, 10 km or Half marathon on or after Plan start. There are at least 28 days between two test races and from the last test race to the primary goal. In the last 8 weeks before the goal a test race is the goal distance or shorter.</p>
  <div class="card"><ul class="races" id="races">${d.races.map(raceRowHTML).join('')}</ul>
    <p class="hint" id="races-empty" hidden>No test races planned.</p>
    <p class="reason" id="races-note" role="alert" hidden></p>
    <button type="button" class="navbtn wide" id="race-add" onclick="addRace()">Add test race</button></div>
  <h2>Plan</h2>
  <p class="muted">The test races by date, with the weeks between them and to the primary goal.</p>
  <div id="goals-overview"></div>
  <div class="notice formerror" id="goals-error" role="alert" hidden></div>
  <button class="donebtn" id="goals-save" type="submit" disabled>Generate new plan</button>
  </form>
  <div id="goals-races">${goalsRacesHTML()}</div></div>`;
  return h;
}

/* ============ Race result and LT proposal: VIEW-01 and VIEW-02 (Feature-007 "Approve LT after race") ============ */
/* The commands with the names from the model */
const LT_COMMANDS={
  record:{name:'Record race result',path:'/api/race-results/record-race-result'},
  approve:{name:'Approve LT',path:'/api/lt-proposal/approve-lt'},
  reject:{name:'Reject LT',path:'/api/lt-proposal/reject-lt'},
};
const RACE_KIND={TEST_RACE:'Test race',PRIMARY_GOAL:'Primary goal'};

let RACES=null;            // RaceResultsView from GET /api/race-results
let RACES_ERROR=false, RACES_LOADING=false, RACE_SAVING=false;
let RDRAFT=null;           // the form in VIEW-01 as the athlete has edited it; what is stored is the results in RACES – separate copies
let PROPOSAL=null;         // LtProposalView from GET /api/lt-proposal
let PROPOSAL_ERROR=false, PROPOSAL_LOADING=false, LT_SAVING=false;
let RECORDED=null;         // the result the athlete has just recorded (EVT-01), for the message at the top of VIEW-02

const raceKey=r=>r.distance+'|'+r.date;
const raceLabel=r=>`${goalName(r.distance,r.distanceInKm)} on ${longDate(r.date)}`;
const kindLabel=r=>r.kind?RACE_KIND[r.kind]+': ':'';
const openRaces=()=>RACES?RACES.races.filter(r=>!r.recorded):[];
/* From the day after the race until the result has been recorded */
const dueRaces=()=>openRaces().filter(r=>r.date<RACES.today);
/* The rule for LT HR in CMD-02 for the race's distance */
function ltHrText(distance){
  if(distance==='TEN_KM')return 'From a 10 km race LT HR = average HR. Without an average HR the proposal has LT pace only.';
  if(distance==='HALF_MARATHON')return 'From a half marathon LT HR = average HR / 0.96. Without an average HR the proposal has LT pace only.';
  if(distance==='DISTANCE_IN_KM')return 'LT HR is only proposed from a 10 km race or a half marathon, so the proposal has LT pace only.';
  return 'One mile and 5 km are run above LT, so they do not change LT HR. The proposal has LT pace only.';
}

/* The form in VIEW-01: the latest race without a result is selected */
function raceFormOf(){const o=openRaces();return {race:o.length?raceKey(o[o.length-1]):'',finishingTime:'',averageHr:''}}
function raceHasChanges(){return !!RDRAFT&&(RDRAFT.finishingTime.trim()!==''||RDRAFT.averageHr.trim()!=='')}

async function loadRaces(){
  if(RACES_LOADING)return;
  RACES_LOADING=true;
  const before=JSON.stringify(RACES), failedBefore=RACES_ERROR;
  try{
    RACES=await api('GET','/api/race-results?date='+iso(todayDate()));RACES_ERROR=false;
    /* The athlete's edits are kept; if the selected race no longer lacks a result, the latest one is selected */
    const fresh=raceFormOf();
    if(!RDRAFT)RDRAFT=fresh;
    else if(!openRaces().some(r=>raceKey(r)===RDRAFT.race))RDRAFT.race=fresh.race;
  }catch(e){if(!RACES)RACES_ERROR=true}
  RACES_LOADING=false;
  if(JSON.stringify(RACES)!==before||RACES_ERROR!==failedBefore)updateRaceViews();
}
function retryRaces(){RACES_ERROR=false;render(true);loadRaces()}
/* Renders VIEW-01 again, or only the messages on Today and the section in Goals, so the forms there are kept */
function updateRaceViews(){
  if(raceResultShown()){if(!RACE_SAVING)render(true);return}
  const p=$('race-prompt');if(p)p.innerHTML=racePromptHTML();
  const g=$('goals-races');if(g)g.innerHTML=goalsRacesHTML();
}

/* The message about an LT proposal (EVT-02) waiting for the athlete */
function proposalNoticeHTML(){
  return `<div class="notice race"><h3>An LT proposal is waiting</h3><p>Approve or reject the new LT. Nothing changes before you approve.</p>
    <button class="donebtn" type="button" onclick="go('#/lt-proposal')">See LT proposal</button></div>`;
}
/* Today: races without a result from the day after the race, and an LT proposal that is waiting */
function racePromptHTML(){
  if(!RACES)return '';
  const due=dueRaces();let h='';
  if(due.length){
    const r=due[due.length-1];
    h+=`<div class="notice race"><h3>Record your race result</h3><p>${esc(kindLabel(r)+raceLabel(r))}${due.length>1?` and ${due.length-1} more`:''}. Your LT is calculated from the result.</p>
      <button class="donebtn" type="button" onclick="go('#/race-result')">Record race result</button></div>`;
  }
  if(RACES.ltProposalPending)h+=proposalNoticeHTML();
  return h;
}
/* Goals: the test races and the primary goal that have been run, with their results */
function goalsRacesHTML(){
  if(!RACES)return '';
  const run=RACES.races, open=openRaces();
  let h=`<h2>Race results</h2>
  <p class="muted">After a test race or the primary goal you record the result. A new LT is calculated from it, and you approve it before it is set.</p><div class="card">`;
  if(run.length)h+=`<ul class="rlist">${run.map(r=>`<li><b>${esc(kindLabel(r)+raceLabel(r))}</b><span class="${r.recorded?'':'muted'}">${r.recorded?fmtDuration(r.finishingTime)+(r.averageHr!=null?` · ${r.averageHr} bpm`:''):'No result yet'}</span></li>`).join('')}</ul>`;
  else h+=`<p class="hint" style="margin:0">The test races and the primary goal are shown here once they have been run.</p>`;
  if(open.length)h+=`<button type="button" class="navbtn wide" onclick="go('#/race-result')">Record race result</button>`;
  if(RACES.ltProposalPending)h+=`<button type="button" class="navbtn wide" onclick="go('#/lt-proposal')">See LT proposal</button>`;
  return h+`</div>`;
}

/* VIEW-01: the athlete's edits are kept in RDRAFT; the screen is not rendered again, so focus and cursor stay where they are */
function onRaceInput(el){RDRAFT[el.name]=el.value;updateRaceForm()}
function updateRaceForm(){
  if(!$('race')||!RDRAFT)return;
  const r=openRaces().find(x=>raceKey(x)===RDRAFT.race);
  $('race-lthr').textContent=r?ltHrText(r.distance):'';
  $('race-save').disabled=RACE_SAVING||!r||!RDRAFT.finishingTime.trim();
}

/* CMD-01 "Record race result": when EVT-01 and (via SVC-01 "LT estimator" and CMD-02) EVT-02 "LT proposed" have been stored,
   the athlete is sent automatically to VIEW-02 "LT proposal". A rejected result keeps the athlete's edits. */
async function saveRaceResult(e){
  e.preventDefault();
  if(RACE_SAVING)return false;
  const err=$('race-error'), d=RDRAFT, race=openRaces().find(r=>raceKey(r)===d.race);
  const fail=m=>{err.textContent=m;err.hidden=false;return false};
  if(!race)return fail('Choose a test race or the primary goal that has been run.');
  const finishingTime=parseDuration(d.finishingTime);
  if(!finishingTime)return fail('Enter the finishing time as h:mm:ss or mm:ss.');
  let averageHr=null;
  if(d.averageHr.trim()){averageHr=parseNum(d.averageHr);if(!(averageHr>0)||!Number.isInteger(averageHr))return fail('Average HR must be a whole number greater than 0.')}
  err.hidden=true;
  const steps=[{...LT_COMMANDS.record,status:'active'}];
  RACE_SAVING=true;$('race-save').disabled=true;showProgress(steps);
  try{
    await api('POST',LT_COMMANDS.record.path+'?date='+iso(todayDate()),{distance:race.distance,date:race.date,finishingTime,averageHr});
    steps[0].status='ok';
  }catch(x){steps[0].status='failed';steps[0].reason=x.status===400&&x.detail?x.detail:SAVE_ERROR}
  RACE_SAVING=false;
  if(steps[0].status==='ok'){
    RECORDED={...race,finishingTime,averageHr};
    RDRAFT=null;PROPOSAL=null;PROPOSAL_ERROR=false;
    closeDialog();
    go('#/lt-proposal');
    loadRaces();
    return false;
  }
  render(true);
  showResult(steps,[['✗',steps[0].name,'Not saved. '+steps[0].reason]],'');
  return false;
}

function raceResultHTML(){
  const head=`<header class="hero" style="--c:var(--test)"><div class="bar"></div><div class="wrap">
    <button class="back" onclick="go('#/goals')">‹ Goals</button><p class="kicker">Running Coach</p><h1>Race result</h1></div></header>`;
  if(!RACES){
    return head+`<div class="wrap">${RACES_ERROR
      ?`<div class="notice" role="alert"><h3>The race results could not be loaded.</h3><button class="donebtn" onclick="retryRaces()">Try again</button></div>`
      :'<p class="muted" style="margin-top:2rem">Loading…</p>'}</div>`;
  }
  const open=openRaces(), done=RACES.races.filter(r=>r.recorded), d=RDRAFT;
  let h=head+`<div class="wrap">
  <p class="muted" style="margin-top:1rem">Record the result of a test race or your primary goal after you have run it. A new LT is calculated from the result with a standard algorithm (Jack Daniels' VDOT), and you approve it before it is set.</p>`;
  if(RACES.ltProposalPending)h+=proposalNoticeHTML();
  if(open.length){
    h+=`<form id="race" onsubmit="return saveRaceResult(event)" novalidate><div class="card">
    <label class="field">Race<select name="race" onchange="onRaceInput(this)">${open.map(r=>`<option value="${esc(raceKey(r))}" ${raceKey(r)===d.race?'selected':''}>${esc(kindLabel(r)+raceLabel(r))}</option>`).join('')}</select></label>
    <label class="field">Finishing time<small>h:mm:ss or mm:ss</small><input name="finishingTime" autocomplete="off" placeholder="21:15" value="${esc(d.finishingTime)}" oninput="onRaceInput(this)"></label>
    <label class="field">Average HR<small>Optional. Beats per minute.</small><input name="averageHr" inputmode="numeric" autocomplete="off" value="${esc(d.averageHr)}" oninput="onRaceInput(this)"></label>
    <p class="hint" id="race-lthr"></p>
    </div>
    <div class="notice formerror" id="race-error" role="alert" hidden></div>
    <button class="donebtn" id="race-save" type="submit" disabled>Save</button>
    </form>`;
  }else{
    h+=`<div class="notice"><h3>No race without a result</h3><p class="muted">${RACES.races.length
      ?'All test races and primary goals that have been run have a result.'
      :'Your test races and your primary goal are shown here once they have been run. Plan them in Goals.'}</p>
      <button type="button" class="navbtn wide" onclick="go('#/goals')">Go to Goals</button></div>`;
  }
  if(done.length){
    h+=`<h2>Recorded results</h2><ul class="days goalplan">${done.map(r=>{const x=parseDate(r.date);
      return `<li><div class="daycard goalcard" style="--c:var(--test)"><div class="d"><b>${SD[(x.getDay()+6)%7]}</b><span>${dShort(x)}</span></div>
        <div><h3>${esc(kindLabel(r)+goalName(r.distance,r.distanceInKm))}</h3><p class="sum">${esc(longDate(r.date))}${r.averageHr!=null?` · average HR ${r.averageHr}`:''}</p></div>
        <div class="t">${fmtDuration(r.finishingTime)}</div></div></li>`}).join('')}</ul>`;
  }
  return h+`</div>`;
}

/* ---------- VIEW-02 "LT proposal" ---------- */
async function loadProposal(){
  if(PROPOSAL_LOADING)return;
  PROPOSAL_LOADING=true;
  const before=JSON.stringify(PROPOSAL), failedBefore=PROPOSAL_ERROR;
  try{PROPOSAL=await api('GET','/api/lt-proposal?date='+iso(todayDate()));PROPOSAL_ERROR=false}
  catch(e){if(!PROPOSAL)PROPOSAL_ERROR=true}
  PROPOSAL_LOADING=false;
  if(proposalShown()&&!LT_SAVING&&(JSON.stringify(PROPOSAL)!==before||PROPOSAL_ERROR!==failedBefore))render(true);
}
function retryProposal(){PROPOSAL_ERROR=false;render(true);loadProposal()}

/* The change from the current LT: beats and seconds per km (negative pace is faster) */
function hrChangeText(n){return n==null?'–':n===0?'No change':(n>0?'+':'−')+Math.abs(n)}
function paceChangeText(n){return n==null?'–':n===0?'No change':(n>0?'+':'−')+fmtPace(Math.abs(n))+(n>0?' slower':' faster')}
/* "now → after approval", or only one value when the zone does not change */
function changeText(now,next,fmt){
  const a=now?fmt(now):'–', b=next?fmt(next):'–';
  return a===b?esc(a):`${esc(a)} → <b>${esc(b)}</b>`;
}

/* CMD-03 "Approve LT" / CMD-04 "Reject LT". After EVT-03, Feature-002 SVC-01 calculates the zones (EVT-05). */
async function decideLt(kind){
  if(LT_SAVING||!PROPOSAL||!PROPOSAL.proposal)return;
  const p=PROPOSAL.proposal, c=PROPOSAL.current, steps=[{...LT_COMMANDS[kind],status:'active'}];
  LT_SAVING=true;render(true);showProgress(steps);
  try{await api('POST',LT_COMMANDS[kind].path);steps[0].status='ok'}
  catch(x){steps[0].status='failed';steps[0].reason=x.status===400&&x.detail?x.detail:SAVE_ERROR}
  const lines=[];
  if(steps[0].status==='failed')lines.push(['✗',steps[0].name,'Not saved. '+steps[0].reason]);
  else{
    RECORDED=null;
    if(kind==='approve'){
      lines.push(['✓','LT approved',`LT HR ${p.ltHr} · LT pace ${fmtPace(p.ltPace)}/km`]);
      /* The profile and the predicted time in Goals follow the new LT */
      await loadProfile();
      const z=k=>PROFILE&&PROFILE.zones.find(x=>x.zone===k);
      if(z('EASY_LONG')&&z('THRESHOLD'))lines.push(['✓','Athlete zones calculated',`Easy/long ${hrText(z('EASY_LONG').hr)} · Threshold ${hrText(z('THRESHOLD').hr)}`]);
      if(GOALS)loadGoals();
    }else{
      lines.push(['✓','LT rejected',c?`LT HR ${c.ltHr} and LT pace ${fmtPace(c.ltPace)}/km stay as they are.`:'Your LT stays as it is.']);
    }
  }
  await loadProposal();
  loadRaces();
  LT_SAVING=false;
  render(true);
  showResult(steps,lines,'');
  /* EVT-03 "LT approved" → Feature-002 EVT-05, after which Feature-003 SVC-01 recalculates the training plan */
  if(kind==='approve'&&steps[0].status==='ok')reloadPlan();
}

function currentLtHTML(c){
  return `<h2>Your current LT</h2><div class="card actmeta">
    <div><b>${c.ltHr}</b><span>LT HR${c.estimated?' (estimated)':''}</span></div>
    <div><b>${fmtPace(c.ltPace)}</b><span>LT pace /km${c.estimated?' (estimated)':''}</span></div>
    <div><b>${c.maxHr}</b><span>max HR${c.maxHrDefault?' (default)':''}</span></div></div>`;
}

function ltProposalHTML(){
  const head=meta=>`<header class="hero" style="--c:var(--test)"><div class="bar"></div><div class="wrap">
    <button class="back" onclick="go('#/race-result')">‹ Race result</button><p class="kicker">Running Coach</p><h1>LT proposal</h1>${meta||''}</div></header>`;
  if(!PROPOSAL){
    return head()+`<div class="wrap">${PROPOSAL_ERROR
      ?`<div class="notice" role="alert"><h3>The LT proposal could not be loaded.</h3><button class="donebtn" onclick="retryProposal()">Try again</button></div>`
      :'<p class="muted" style="margin-top:2rem">Loading…</p>'}</div>`;
  }
  const v=PROPOSAL, p=v.proposal, c=v.current;
  if(!p){
    return head()+`<div class="wrap"><div class="notice"><h3>There is no LT proposal</h3>
      <p class="muted">A new LT is proposed when you record the result of a test race or your primary goal.</p>
      <button type="button" class="navbtn wide" onclick="go('#/race-result')">Record race result</button></div>
      ${c?currentLtHTML(c):''}</div>`;
  }
  const r=p.race;
  const meta=`<div class="meta"><div><b>${fmtPace(p.proposedLtPace)}</b><span>proposed LT pace /km</span></div>
    <div><b>${p.proposedLtHr!=null?p.proposedLtHr:(p.ltHr??'–')}</b><span>${p.proposedLtHr!=null?'proposed LT HR':'LT HR (unchanged)'}</span></div></div>`;
  let h=head(meta)+`<div class="wrap">`;
  if(RECORDED&&RECORDED.date===r.date&&RECORDED.distance===r.distance){
    h+=`<div class="notice race"><h3>Race result recorded</h3><p>${esc(kindLabel(RECORDED)+raceLabel(RECORDED))} in ${fmtDuration(RECORDED.finishingTime)}. Your new LT has been calculated from the result.</p></div>`;
  }
  h+=`<p class="muted" style="margin-top:1rem">Nothing changes before you approve. Approve the proposal to set your LT HR and LT pace and calculate your zones, or reject it, for example after a race in heat or on a bad day.</p>
  <h2>From the race</h2>
  <div class="card"><p style="margin:0"><b>${esc(kindLabel(r)+goalName(r.distance,r.distanceInKm))}</b> on ${esc(longDate(r.date))}</p>
    <div class="actmeta" style="margin-top:.6rem"><div><b>${r.finishingTime!=null?fmtDuration(r.finishingTime):'–'}</b><span>finishing time</span></div>
    <div><b>${r.averageHr??'–'}</b><span>average HR</span></div></div></div>
  <h2>Current and proposed LT</h2>
  <div class="card tablewrap"><table><thead><tr><th></th><th>Current</th><th>Proposed</th><th>Change</th></tr></thead><tbody>
    <tr><td><b>LT HR</b></td><td class="n">${c?c.ltHr:'–'}</td><td class="n">${p.proposedLtHr!=null?p.proposedLtHr:'Unchanged'}</td><td class="n">${hrChangeText(p.ltHrChange)}</td></tr>
    <tr><td><b>LT pace /km</b></td><td class="n">${c?fmtPace(c.ltPace):'–'}</td><td class="n">${fmtPace(p.proposedLtPace)}</td><td class="n">${paceChangeText(p.ltPaceChange)}</td></tr>
  </tbody></table></div>`;
  if(p.proposedLtHr==null)h+=`<p class="hint">${esc(ltHrText(r.distance))}</p>`;
  h+=`<h2>How the zones change</h2>
  <p class="muted">Calculated from LT HR ${p.ltHr??'–'} and LT pace ${fmtPace(p.ltPace)}/km with max HR ${p.maxHr}, as when LT is updated in your running profile.</p>`;
  if(p.zones.length){
    h+=`<div class="card tablewrap"><table class="zones"><thead><tr><th>Zone</th><th>HR</th><th>Pace /km</th></tr></thead><tbody>
    ${p.zones.map(z=>`<tr><td><b>${esc(zoneName(z.zone))}</b></td><td class="n">${changeText(z.currentHr,z.proposedHr,hrText)}</td><td class="n">${changeText(z.currentPace,z.proposedPace,paceText)}</td></tr>`).join('')}
    </tbody></table></div>`;
  }
  h+=`<h2>Threshold workouts of the last 4 weeks</h2>
  <p class="muted">Compare the proposal with the threshold workouts you have completed since ${esc(longDate(v.thresholdActivitiesFrom))}.</p>`;
  if(v.thresholdActivities.length){
    h+=`<ul class="days goalplan">${v.thresholdActivities.map(a=>{const x=parseDate(a.date);
      return `<li><div class="daycard goalcard" style="--c:var(--thr)"><div class="d"><b>${SD[(x.getDay()+6)%7]}</b><span>${dShort(x)}</span></div>
        <div><h3>${esc(a.title)}</h3><p class="sum">Pace ${esc(a.pace)} · HR ${esc(a.hr)}</p></div>
        <div class="t">${a.duration!=null?fmtDuration(a.duration):'✓'}${a.distance!=null?`<small>${esc(a.distance)} km</small>`:''}</div></div></li>`}).join('')}</ul>`;
  }else h+=`<p class="hint">No completed threshold workouts in the last 4 weeks.</p>`;
  if(p.problem)h+=`<div class="notice" role="alert"><h3>The LT cannot be approved</h3><p>${esc(p.problem)}</p></div>`;
  h+=`<button class="donebtn" type="button" id="lt-approve" onclick="decideLt('approve')" ${LT_SAVING||p.problem?'disabled':''}>Approve LT</button>
  <button class="navbtn wide" type="button" id="lt-reject" onclick="decideLt('reject')" ${LT_SAVING?'disabled':''}>Reject LT</button>`;
  return h+`</div>`;
}

/* ============ Athlete Settings: VIEW-01 (Feature-008 "Manage app settings") ============ */
let SETTINGS=null;         // AthleteSettingsView from GET /api/athlete-settings, with coachFeedback from the Coach app (GET /api/coach/settings)
let SETTINGS_ERROR=false, SETTINGS_LOADING=false, KEY_SAVING=false;

/* Athlete settings (Athlete app, Feature-008) and the coach feedback settings (Coach app, Feature-015) */
async function fetchSettings(){
  const [settings,coach,health]=await Promise.all([api('GET','/api/athlete-settings?date='+iso(todayDate())),api('GET','/api/coach/settings'),api('GET','/api/health-data-consent')]);
  HEALTH=health;
  return {...settings,coachFeedback:coach,healthData:health};
}
async function loadSettings(){
  if(SETTINGS_LOADING)return;
  SETTINGS_LOADING=true;
  const before=JSON.stringify(SETTINGS), failedBefore=SETTINGS_ERROR;
  try{SETTINGS=await fetchSettings();SETTINGS_ERROR=false}
  catch(e){if(!SETTINGS)SETTINGS_ERROR=true}
  SETTINGS_LOADING=false;
  if(settingsShown()&&!KEY_SAVING&&!keyHasInput()&&(JSON.stringify(SETTINGS)!==before||SETTINGS_ERROR!==failedBefore))render(true);
}
function retrySettings(){SETTINGS_ERROR=false;render(true);loadSettings()}
function keyHasInput(){const f=$('garmin-key');return !!f&&(f.elements.apiKey.value!==''||f.elements.expiry.value!=='')}
function onKeyInput(){const f=$('garmin-key');$('key-save').disabled=KEY_SAVING||!f.elements.apiKey.value.trim()||!f.elements.expiry.value}
function instantText(s){const x=new Date(s);return isNaN(x)?'':`${dLong(x)} ${x.getFullYear()} ${hhmm(x)}`}

/* CMD-02 "Set Garmin Connect API key": the server checks the key with Garmin (SVC-02 → CMD-01) and connects it (SVC-03 →
   CMD-03) before it answers. The message afterwards shows the stored Events. The key is never shown again, so the field is cleared. */
async function saveKey(e){
  e.preventDefault();
  if(KEY_SAVING)return false;
  const f=e.target, err=$('key-error'), apiKey=f.elements.apiKey.value.trim(), expiry=f.elements.expiry.value;
  const fail=m=>{err.textContent=m;err.hidden=false;return false};
  if(!apiKey)return fail('Enter the Garmin Connect API key.');
  if(!expiry)return fail('Enter the date the key expires, as you chose it on Garmin Connect.');
  err.hidden=true;
  const steps=[{name:'Set Garmin Connect API key',status:'active'}];
  KEY_SAVING=true;$('key-save').disabled=true;showProgress(steps);
  try{await api('POST','/api/athlete-settings/set-garmin-connect-api-key?date='+iso(todayDate()),{apiKey,expiry});steps[0].status='ok'}
  catch(x){steps[0].status='failed';steps[0].reason=x.status===400&&x.detail?x.detail:SAVE_ERROR}
  if(steps[0].status==='failed'){
    KEY_SAVING=false;onKeyInput();
    showResult(steps,[['✗',steps[0].name,'Not saved. '+steps[0].reason]],'','Not saved');
    return false;
  }
  f.reset();
  try{SETTINGS=await fetchSettings();SETTINGS_ERROR=false}catch(x){}
  KEY_SAVING=false;
  render(true);
  const g=SETTINGS&&SETTINGS.garminConnect, lines=[['✓','Garmin Connect API key updated',`Expires ${longDate(expiry)}`]];
  let title='Saved';
  if(g&&g.failure){lines.push(['✗','Garmin connection failed',g.failure]);title='Garmin rejected the key'}
  else if(g&&g.connected&&!g.checking){
    lines.push(['✓','Garmin Connected','Garmin Connect accepted the key.']);
    lines.push(['✓','Garmin Connect account connected','You can choose your Garmin activity when you complete a workout.']);
    title='Garmin Connect connected';
  }
  showResult(steps,lines,'',title);
  return false;
}

function settingsHTML(){
  const head=`<header class="hero"><div class="wrap"><button class="back" onclick="go('#/profile')">‹ Profile</button>
    <p class="kicker">Running Coach</p><h1>Athlete settings</h1></div></header>`;
  if(!SETTINGS){
    return head+`<div class="wrap">${SETTINGS_ERROR
      ?`<div class="notice" role="alert"><h3>The settings could not be loaded.</h3><button class="donebtn" onclick="retrySettings()">Try again</button></div>`
      :'<p class="muted" style="margin-top:2rem">Loading…</p>'}</div>`;
  }
  const g=SETTINGS.garminConnect;
  let h=head+`<div class="wrap">${healthDataHTML()}<h2>Garmin Connect</h2>
  <p class="muted">Connect Garmin Connect, so you can choose the Garmin activity you ran when you complete a workout. Running Coach only reads from Garmin Connect: your activities, the workouts performed in them and your heart rate zones.</p>`;
  if(g.connected&&!g.expired)h+=`<div class="notice ok"><h3>Garmin Connect is connected</h3><p>The key expires ${esc(longDate(g.expiry))}.${g.connectedAt?` Connected ${esc(instantText(g.connectedAt))}.`:''}</p></div>`;
  else if(g.connected)h+=`<div class="notice" role="alert"><h3>Connect Garmin again</h3><p>The key expired ${esc(longDate(g.expiry))}. Create a new key on Garmin Connect and enter it below.</p></div>`;
  else h+=`<div class="notice"><h3>Garmin Connect is not connected</h3><p>Enter a Personal API key from Garmin Connect below.</p></div>`;
  if(g.checking)h+=`<div class="notice"><h3>The key is being checked</h3><p>Garmin Connect has not answered yet.</p></div>`;
  if(g.failure){
    h+=`<div class="notice" role="alert"><h3>Garmin connection failed</h3><p>${esc(g.failure)}</p>
      <p class="muted">The key has been discarded${g.failedAt?` (${esc(instantText(g.failedAt))})`:''}.${g.connected?' The connected key is still used.':''}</p></div>`;
  }
  h+=`<h2>${g.connected?'New key':'Connect'}</h2>
  <form id="garmin-key" onsubmit="return saveKey(event)" novalidate><div class="card">
    <label class="field">Personal API key<small>Create a Personal API key on Garmin Connect Web and copy it here. Garmin shows it only once. It is stored encrypted and never shown again.</small>
      <input type="password" name="apiKey" autocomplete="off" autocapitalize="off" spellcheck="false" oninput="onKeyInput()"></label>
    <label class="field">Expiry date<small>The date the key expires, as you chose it on Garmin Connect. Garmin does not tell Running Coach.</small>
      <input type="date" name="expiry" min="${iso(todayDate())}" oninput="onKeyInput()"></label>
    <p class="hint">The key is checked with Garmin Connect when you save, and it is only used if Garmin accepts it.</p>
  </div>
  <div class="notice formerror" id="key-error" role="alert" hidden></div>
  <button class="donebtn" id="key-save" type="submit" disabled>Save</button>
  </form>`;
  /* Feature-015 CMD-01 "Set coach feedback" (Coach app): the consent to coach feedback with AI */
  const c=SETTINGS.coachFeedback||{aiFeedback:false};
  h+=`<h2>Coach feedback</h2>
  <p class="muted">The coach assesses each completed workout by the same rules either way. With AI, ChatGPT (OpenAI) writes the feedback as a coach from the assessment, your plan and your earlier workouts. The workout, the activity and the assessment are sent to OpenAI without your name, email, birthdate, GPS positions or free text – see the <a href="/privacy">Privacy policy</a>. AI feedback also requires your consent to health data.</p>
  <form id="coach-form" onsubmit="return saveCoach(event)" novalidate><div class="card">
    <label class="check"><input type="radio" name="ai" value="false" ${c.aiFeedback?'':'checked'} onchange="onCoachInput()">Without AI – written from templates</label>
    <label class="check"><input type="radio" name="ai" value="true" ${c.aiFeedback?'checked':''} onchange="onCoachInput()">With AI – written by ChatGPT (I consent)</label>
    ${c.aiFeedback&&c.healthDataPaused?'<p class="hint">AI feedback is paused until you give your consent to health data.</p>':''}
  </div>
  <div class="notice formerror" id="coach-error" role="alert" hidden></div>
  <button class="donebtn" id="coach-save" type="submit" disabled>Save</button>
  </form></div>`;
  return h;
}
function onCoachInput(){
  const f=$('coach-form');if(!f)return;
  const ai=f.elements.ai.value==='true', c=SETTINGS.coachFeedback||{};
  $('coach-save').disabled=ai===!!c.aiFeedback;
}
async function saveCoach(e){
  e.preventDefault();
  const f=e.target, aiFeedback=f.elements.ai.value==='true';
  const steps=[{name:'Set coach feedback',status:'active'}];showProgress(steps);
  try{await api('POST','/api/coach/settings',{aiFeedback});steps[0].status='ok'}
  catch(x){steps[0].status='failed';steps[0].reason=x.status===400&&x.detail?x.detail:SAVE_ERROR}
  if(steps[0].status==='ok'){try{SETTINGS=await fetchSettings()}catch(x){}render(true)}
  showResult(steps,steps[0].status==='ok'?[['✓','Coach feedback set',aiFeedback?'Written with AI':'Written from templates']]:[['✗',steps[0].name,'Not saved. '+steps[0].reason]],'',steps[0].status==='ok'?'Saved':'Not saved');
  return false;
}
/* Feature-016 CMD-01 "Set health data consent": give, withdraw and give again */
function healthDataHTML(){
  const hc=SETTINGS.healthData||{consent:false,changedAt:null};
  return `<h2>Health data</h2>
  <p class="muted">Heart rate, LT, zones, race results, Effort, Feel and your completed activities are health data. NextStep only uses them with your consent. Without it the health features are paused: workouts can only be marked as completed, and the training plan and coach feedback are not updated. Your stored data is kept and shown again when you give the consent. See the <a href="/privacy">Privacy policy</a>.</p>
  <div class="card"><p style="margin:0"><b>${hc.consent?'You have consented to health data.':'You have not consented to health data.'}</b>${hc.changedAt?`<br><span class="muted">Since ${esc(instantText(hc.changedAt))}.</span>`:''}</p>
    <button class="${hc.consent?'navbtn wide':'donebtn'}" type="button" onclick="setHealthConsent(${!hc.consent})" style="margin-top:.8rem">${hc.consent?'Withdraw consent':'Give consent'}</button></div>`;
}
async function setHealthConsent(consent){
  const steps=[{name:consent?'Give consent to health data':'Withdraw consent to health data',status:'active'}];showProgress(steps);
  try{await api('POST','/api/health-data-consent',{consent});steps[0].status='ok'}
  catch(x){steps[0].status='failed';steps[0].reason=x.status===400&&x.detail?x.detail:SAVE_ERROR}
  if(steps[0].status==='ok'){try{SETTINGS=await fetchSettings()}catch(x){}PROFILE=null;STATS=null;await refresh(true)}
  showResult(steps,steps[0].status==='ok'?[['✓',consent?'Consent given':'Consent withdrawn',consent?'The health features are on.':'The health features are paused.']]:[['✗',steps[0].name,'Not saved. '+steps[0].reason]],'',steps[0].status==='ok'?'Saved':'Not saved');
}

/* ============ Feature-017 VIEW-01 "AI settings" (Coach): the admin sets NextStep's OpenAI API key ============ */
let AI_SETTINGS=null, AI_SETTINGS_ERROR='';
async function loadAiSettings(){
  try{AI_SETTINGS=await api('GET','/api/coach/admin/ai-settings');AI_SETTINGS_ERROR=''}
  catch(x){AI_SETTINGS_ERROR=x.status===403?'Only the admin can change the AI settings.':'The AI settings could not be loaded.'}
  render(true);
}
function aiSettingsHTML(){
  const head=`<header class="hero"><div class="wrap"><button class="back" onclick="go('#/profile')">‹ Profile</button><p class="kicker">Admin</p><h1>AI settings</h1></div></header>`;
  if(AI_SETTINGS_ERROR)return head+`<div class="wrap"><div class="notice" role="alert"><p>${esc(AI_SETTINGS_ERROR)}</p></div></div>`;
  if(!AI_SETTINGS)return head+`<div class="wrap"><p class="muted" style="margin-top:2rem">Loading…</p></div>`;
  const a=AI_SETTINGS;
  const status=a.keySet?`A key is set (${esc(instantText(a.setAt))}).`:a.configuredKey?'No key is set here; the key from the server configuration is used.':'No key is set. The coach feedback is written from templates.';
  return head+`<div class="wrap">
  <p class="muted" style="margin-top:1rem">NextStep's own OpenAI API key, used by the AI coach for every athlete who has consented to coach feedback with AI. Model: ${esc(a.model)}.</p>
  <div class="notice ${a.keySet||a.configuredKey?'ok':''}"><p style="margin:0">${status}</p></div>
  <form id="ai-key-form" onsubmit="return saveAiKey(event)" novalidate><div class="card">
    <label class="field">${a.keySet?'New OpenAI API key':'OpenAI API key'}<small>Create a key on platform.openai.com and copy it here. It is stored encrypted and never shown again; a new key replaces the old one.</small>
      <input type="password" name="aiApiKey" autocomplete="off" autocapitalize="off" spellcheck="false"></label></div>
    <div class="notice formerror" id="ai-key-error" role="alert" hidden></div>
    <button class="donebtn" type="submit">Save</button></form></div>`;
}
async function saveAiKey(e){
  e.preventDefault();
  const f=e.target, err=$('ai-key-error'), key=f.elements.aiApiKey.value.trim();
  if(!key){err.textContent='Enter the OpenAI API key.';err.hidden=false;return false}
  err.hidden=true;
  const steps=[{name:'Set AI API key',status:'active'}];showProgress(steps);
  try{await api('POST','/api/coach/admin/ai-settings',{aiApiKey:key});steps[0].status='ok'}
  catch(x){steps[0].status='failed';steps[0].reason=[400,403].includes(x.status)&&x.detail?x.detail:SAVE_ERROR}
  f.reset();
  if(steps[0].status==='ok')await loadAiSettings();
  showResult(steps,steps[0].status==='ok'?[['✓','AI API key set','The key is stored encrypted and is not shown again.']]:[['✗',steps[0].name,'Not saved. '+steps[0].reason]],'',steps[0].status==='ok'?'Saved':'Not saved');
  return false;
}

function show(html,tab,keepScroll){
  for(const t of ['today','plan','profile','goals','stats'])$('tab-'+t).classList.toggle('on',t===tab);
  const y=window.scrollY;
  $('app').innerHTML=`<main${keepScroll?'':' class="view"'}>${html}</main>`;
  window.scrollTo(0,keepScroll?y:0);
  const on=document.querySelector('.wk.on');if(on&&!keepScroll)on.scrollIntoView({inline:'center',block:'nearest'});
}

function render(keepScroll){
  const h=location.hash||'#/';
  /* Profile is fetched on its own and does not depend on the training plan */
  if(h==='#/profile'){
    if(!PROFILE&&!PROFILE_ERROR)loadProfile();
    show(profileHTML(),'profile',keepScroll);
    return;
  }
  /* Feature-017 VIEW-01 "AI settings" for the admin belongs to the Profile tab */
  if(h==='#/admin/ai'){
    if(!AI_SETTINGS&&!AI_SETTINGS_ERROR)loadAiSettings();
    show(aiSettingsHTML(),'profile',keepScroll);
    return;
  }
  /* Feature-008 VIEW-01 "Athlete Settings" belongs to the Profile tab */
  if(h==='#/settings'){
    if(!SETTINGS&&!SETTINGS_ERROR)loadSettings();
    show(settingsHTML(),'profile',keepScroll);
    return;
  }
  /* Goals is also fetched on its own */
  if(h==='#/goals'){
    if(!GOALS&&!GOALS_ERROR)loadGoals();
    if(!RACES&&!RACES_ERROR)loadRaces();
    show(goalsHTML(),'goals',keepScroll);
    updateGoalsForm();
    return;
  }
  /* Feature-011: VIEW-01 "Statistics" is fetched on its own */
  if(h==='#/statistics'){
    if(!STATS&&!STATS_ERROR&&!STATS_NONE)loadStats();
    show(statsHTML(),'stats',keepScroll);
    return;
  }
  /* Feature-007: VIEW-01 "Race result" and VIEW-02 "LT proposal" belong to the Goals tab */
  if(h==='#/race-result'){
    if(!RACES&&!RACES_ERROR)loadRaces();
    show(raceResultHTML(),'goals',keepScroll);
    updateRaceForm();
    return;
  }
  if(h==='#/lt-proposal'){
    if(!PROPOSAL&&!PROPOSAL_ERROR)loadProposal();
    show(ltProposalHTML(),'goals',keepScroll);
    return;
  }
  if(!PLAN&&MISSING){show(noPlanHTML(),'today',keepScroll);return}
  if(!PLAN){
    $('app').innerHTML=`<main class="view"><div class="wrap">${LOAD_ERROR
      ?`<div class="notice" role="alert"><h3>The training plan could not be loaded.</h3><button class="donebtn" onclick="start()">Try again</button></div>`
      :'<p class="muted" style="margin-top:2rem">Loading…</p>'}</div></main>`;
    return;
  }
  let html, tab='today', m;
  if((m=h.match(/^#\/week\/(\d+)$/))){html=weekHTML(Math.min(NW(),Math.max(1,+m[1])));tab='plan'}
  else if((m=h.match(/^#\/workout\/(\d+)\/(\d)$/))&&workoutAt(+m[1],+m[2])){html=detailHTML(workoutAt(+m[1],+m[2]),{back:true});tab='plan'}
  else html=todayHTML();
  show(html,tab,keepScroll);
}

async function start(){
  LOAD_ERROR=false;render();
  loadRaces();
  try{await load()}catch(e){LOAD_ERROR=true}
  render();
}
/* The profile is fetched again when the athlete returns to it, unless there are unsaved edits */
const profileShown=()=>(location.hash||'#/')==='#/profile';
function refreshProfile(){if(profileShown()&&PROFILE&&!SAVING&&!hasChanges())loadProfile()}
/* The same applies to Goals; the predicted time follows the LT pace from the profile */
const goalsShown=()=>(location.hash||'#/')==='#/goals';
function refreshGoals(){if(goalsShown()&&GOALS&&!GOALS_SAVING&&!goalHasChanges())loadGoals()}
/* The races and the LT proposal (Feature-007) are fetched again on Today, Goals and the two screens, unless the athlete is entering a result */
const raceResultShown=()=>(location.hash||'#/')==='#/race-result';
const proposalShown=()=>(location.hash||'#/')==='#/lt-proposal';
function refreshRaces(){
  const h=location.hash||'#/';
  if(RACES&&!RACE_SAVING&&['#/','#/goals','#/race-result'].includes(h)&&!(h==='#/race-result'&&raceHasChanges()))loadRaces();
}
function refreshProposal(){if(proposalShown()&&PROPOSAL&&!LT_SAVING)loadProposal()}
/* Athlete Settings is fetched again when the athlete returns, unless something has been entered in the form */
const settingsShown=()=>(location.hash||'#/')==='#/settings';
function refreshSettings(){if(settingsShown()&&SETTINGS&&!KEY_SAVING&&!keyHasInput())loadSettings()}
window.addEventListener('hashchange',()=>{if(PICK)closePick();render();refreshProfile();refreshGoals();refreshRaces();refreshProposal();refreshSettings();refreshStats()});
document.addEventListener('visibilitychange',()=>{
  if(document.visibilityState!=='visible')return;
  if(PLAN||MISSING)refresh(false);
  refreshProfile();
  refreshGoals();
  refreshRaces();
  refreshProposal();
  refreshSettings();
  refreshStats();
});
/* The dialog cannot be closed while Save is running */
$('dialog').addEventListener('cancel',e=>{if(SAVING||GOALS_SAVING||RACE_SAVING||LT_SAVING||KEY_SAVING||(PICK&&PICK.saving))e.preventDefault()});
/* If the Garmin activity choice is closed (Escape or Cancel), it is forgotten */
$('dialog').addEventListener('close',()=>{PICK=null});
start();
