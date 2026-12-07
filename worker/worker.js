// "30 Minutes of Chanukah" server: receives usage events + diagnostic reports, serves remote settings
// (playlist / theme) to the app, and hosts the admin dashboard at /admin.
// Storage: D1 binding "DB". Optional env var ADMIN_PASSWORD (default: "admin").

const json = (o, s = 200) =>
  new Response(JSON.stringify(o), { status: s, headers: { "content-type": "application/json", "cache-control": "no-store" } });

function authed(req, env) {
  const h = req.headers.get("authorization") || "";
  if (!h.startsWith("Basic ")) return false;
  let pass = "";
  try { pass = atob(h.slice(6)).split(":").slice(1).join(":"); } catch { return false; }
  return pass === (env.ADMIN_PASSWORD || "admin");
}
const askAuth = () =>
  new Response("Password required", { status: 401, headers: { "www-authenticate": 'Basic realm="Chanukah30 admin"' } });

async function cfgGet(env, key, def) {
  const r = await env.DB.prepare("SELECT value FROM config WHERE key=?").bind(key).first();
  if (!r) return def;
  try { return JSON.parse(r.value); } catch { return def; }
}
const cfgSet = (env, key, val) =>
  env.DB.prepare("INSERT INTO config (key,value) VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value")
    .bind(key, JSON.stringify(val)).run();

const COUNTER = { open: "opens", start: "sessions_started", complete: "sessions_completed",
                  lockout: "lockouts", emergency: "emergencies", play: "plays" };
const s = (v, n = 120) => String(v ?? "").slice(0, n);

export default {
  async fetch(req, env) {
    try {
      return await handle(req, env);
    } catch (e) {
      try {
        await env.DB.prepare("INSERT INTO errors (path, size, message) VALUES (?,?,?)")
          .bind(new URL(req.url).pathname, Number(req.headers.get("content-length")) || 0, String(e && e.message || e).slice(0, 500)).run();
      } catch {}
      return new Response("error: " + String(e && e.message || e).slice(0, 200), { status: 500 });
    }
  },
};

async function handle(req, env) {
    const url = new URL(req.url);
    const path = url.pathname;

    // ---------- public: from the app ----------
    if (req.method === "POST" && (path === "/" || path === "/api/log")) {
      const body = (await req.text()).slice(0, 200000);
      if (body.length < 20) return new Response("empty", { status: 400 });
      const g = (re) => (body.match(re) || [])[1] || "";
      const crashed = /CRASH in thread|FATAL EXCEPTION/.test(body) ? 1 : 0;
      await env.DB.prepare("INSERT INTO logs (name, device, version, crashed, body) VALUES (?,?,?,?,?)")
        .bind(s(g(/^Name: (.*)$/m)), s(g(/^Device: (.*)$/m)), s(g(/^Chanukah30 (\S+)/m), 20), crashed, body).run();
      return new Response("saved");
    }

    if (req.method === "POST" && path === "/api/event") {
      let e; try { e = await req.json(); } catch { return new Response("bad", { status: 400 }); }
      const id = s(e.id, 64); const col = COUNTER[e.event];
      if (!id || !col) return new Response("bad", { status: 400 });
      await env.DB.prepare(
        `INSERT INTO devices (id, manufacturer, model, device_name, os, api, app_version, locale, ${col})
         VALUES (?,?,?,?,?,?,?,?,1)
         ON CONFLICT(id) DO UPDATE SET last_seen=CURRENT_TIMESTAMP, manufacturer=excluded.manufacturer,
           model=excluded.model, device_name=excluded.device_name, os=excluded.os, api=excluded.api,
           app_version=excluded.app_version, locale=excluded.locale, ${col}=${col}+1`
      ).bind(id, s(e.manufacturer, 40), s(e.model, 60), s(e.deviceName, 60), s(e.os, 30),
             Number(e.api) || 0, s(e.version, 20), s(e.locale, 20)).run();
      if (e.event === "play")
        await env.DB.prepare("INSERT INTO plays (device_id, title) VALUES (?,?)").bind(id, s(e.title)).run();
      return new Response("ok");
    }

    if (req.method === "GET" && path === "/api/config") {
      const playlist = await cfgGet(env, "playlist", []);
      const themes = await cfgGet(env, "themes", []);
      const active = await cfgGet(env, "active_theme", "");
      const t = themes.find((x) => x.name === active);
      const flagsAll = await cfgGet(env, "flags", {});
      const dev = await env.DB.prepare("SELECT grp FROM devices WHERE id=?").bind(s(url.searchParams.get("id"), 64)).first();
      const flags = Object.assign({}, flagsAll["*"] || {}, (dev && dev.grp && flagsAll[dev.grp]) || {});
      return json({ playlist, theme: t ? t.colors : null, flags });
    }

    // Targeted updates: which release (if any) is meant for this phone.
    if (req.method === "GET" && path === "/api/update") {
      const id = s(url.searchParams.get("id"), 64);
      const have = Number(url.searchParams.get("c")) || 0;
      const dev = (await env.DB.prepare("SELECT grp, model FROM devices WHERE id=?").bind(id).first()) || {};
      const rels = (await env.DB.prepare("SELECT * FROM releases WHERE active=1 ORDER BY version_code DESC").all()).results;
      const hit = rels.find((r) => {
        if (r.version_code <= have) return false;
        const t = r.target || "";
        return t === "all" || t === "device:" + id || (dev.grp && t === "group:" + dev.grp) ||
          (t.startsWith("model:") && (dev.model || "").toLowerCase().includes(t.slice(6).toLowerCase()));
      });
      if (!hit) return json({});
      return json({ versionName: hit.version_name, versionCode: hit.version_code, notes: hit.notes || "",
        url: "https://drive.usercontent.google.com/download?id=" + encodeURIComponent(hit.file_id) + "&export=download&confirm=t" });
    }

    // ---------- admin ----------
    if (path === "/admin" || path === "/admin/") {
      if (!authed(req, env)) return askAuth();
      return new Response(PAGE, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" } });
    }
    if (path.startsWith("/admin/api/")) {
      if (!authed(req, env)) return askAuth();
      const db = env.DB;
      const rows = async (sql, ...b) => (await db.prepare(sql).bind(...b).all()).results;

      if (path === "/admin/api/summary") {
        const one = (sql) => db.prepare(sql).first();
        return json({
          totals: await one(`SELECT COUNT(*) devices,
            SUM(last_seen > datetime('now','-1 day')) active_1d, SUM(last_seen > datetime('now','-7 day')) active_7d,
            SUM(opens) opens, SUM(sessions_started) started, SUM(sessions_completed) completed,
            SUM(lockouts) lockouts, SUM(emergencies) emergencies FROM devices`),
          os: await rows("SELECT os k, COUNT(*) n FROM devices GROUP BY os ORDER BY n DESC"),
          models: await rows("SELECT manufacturer||' '||model k, COUNT(*) n FROM devices GROUP BY k ORDER BY n DESC LIMIT 15"),
          versions: await rows("SELECT app_version k, COUNT(*) n FROM devices GROUP BY app_version ORDER BY n DESC"),
          topTracks: await rows("SELECT title k, COUNT(*) n FROM plays GROUP BY title ORDER BY n DESC LIMIT 10"),
          recentPlays: await rows("SELECT p.at, p.title, d.model FROM plays p LEFT JOIN devices d ON d.id=p.device_id ORDER BY p.id DESC LIMIT 25"),
          logs: await one("SELECT COUNT(*) total, SUM(status='new') new_, SUM(status='fixed') fixed FROM logs"),
        });
      }
      if (path === "/admin/api/releases") return json(await rows("SELECT * FROM releases ORDER BY id DESC"));
      if (req.method === "POST" && path === "/admin/api/release") {
        const b = await req.json();
        if (b.action === "add") {
          const m = String(b.file || "").match(/[-\w]{25,}/); // accepts a Drive link or a bare file id
          if (!m) return json({ error: "need a Drive file id or link" }, 400);
          await db.prepare("INSERT INTO releases (version_name, version_code, file_id, notes, target) VALUES (?,?,?,?,?)")
            .bind(s(b.version_name, 30), Number(b.version_code) || 0, m[0], s(b.notes, 500), s(b.target, 100)).run();
        } else if (b.action === "toggle") {
          await db.prepare("UPDATE releases SET active = 1 - active WHERE id=?").bind(Number(b.id)).run();
        } else if (b.action === "delete") {
          await db.prepare("DELETE FROM releases WHERE id=?").bind(Number(b.id)).run();
        }
        return json({ ok: true });
      }
      if (req.method === "POST" && path === "/admin/api/device") {
        const b = await req.json();
        await db.prepare("UPDATE devices SET grp=? WHERE id=?").bind(s(b.grp, 30), s(b.id, 64)).run();
        return json({ ok: true });
      }
      if (path === "/admin/api/devices") return json(await rows("SELECT * FROM devices ORDER BY last_seen DESC LIMIT 500"));
      if (path === "/admin/api/logs")
        return json(await rows("SELECT id, received_at, name, device, version, crashed, status, note, fixed_in FROM logs ORDER BY id DESC LIMIT 200"));
      if (path === "/admin/api/log")
        return json(await db.prepare("SELECT * FROM logs WHERE id=?").bind(Number(url.searchParams.get("id"))).first());
      if (req.method === "POST" && path === "/admin/api/log/status") {
        const b = await req.json();
        await db.prepare("UPDATE logs SET status=?, note=?, fixed_in=?, handled_at=CURRENT_TIMESTAMP WHERE id=?")
          .bind(s(b.status, 20), s(b.note, 2000), s(b.fixed_in, 40), Number(b.id)).run();
        return json({ ok: true });
      }
      if (path === "/admin/api/config" && req.method === "GET")
        return json({ playlist: await cfgGet(env, "playlist", []), themes: await cfgGet(env, "themes", []),
                      active_theme: await cfgGet(env, "active_theme", ""), flags: await cfgGet(env, "flags", {}) });
      if (path === "/admin/api/config" && req.method === "POST") {
        const b = await req.json();
        if (!["playlist", "themes", "active_theme", "flags"].includes(b.key)) return json({ error: "bad key" }, 400);
        await cfgSet(env, b.key, b.value);
        return json({ ok: true });
      }
      return json({ error: "not found" }, 404);
    }
    return new Response("30 Minutes of Chanukah");
}

const PAGE = `<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Chanukah30 admin</title><style>
*{box-sizing:border-box}body{margin:0;font:14px system-ui,sans-serif;background:#0d1226;color:#f1e8d0}
header{padding:14px 18px;background:#151c3a;display:flex;gap:14px;align-items:center;flex-wrap:wrap;position:sticky;top:0}
h1{font-size:17px;margin:0;color:#f7d77b}nav button{background:none;border:0;color:#cdbf9a;font-size:14px;padding:8px 12px;cursor:pointer;border-radius:8px}
nav button.on{background:#2b3560;color:#fff}main{padding:16px;max-width:1100px;margin:auto}
.cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(130px,1fr));gap:10px;margin-bottom:16px}
.card{background:#171f42;border-radius:12px;padding:12px}.card b{display:block;font-size:24px;color:#f7d77b}
.card span{color:#a9a58f;font-size:12px}.box{background:#171f42;border-radius:12px;padding:14px;margin-bottom:14px;overflow-x:auto}
h2{font-size:14px;margin:0 0 8px;color:#f7d77b}table{border-collapse:collapse;width:100%}td,th{padding:6px 8px;text-align:left;border-bottom:1px solid #263061;white-space:nowrap}
th{color:#a9a58f;font-weight:500}tr.click{cursor:pointer}tr.click:hover{background:#1f2954}
input,select,textarea,button.b{background:#0d1226;color:#f1e8d0;border:1px solid #384479;border-radius:8px;padding:7px 9px;font:inherit}
button.b{background:#f7d77b;color:#1a1030;border:0;font-weight:600;cursor:pointer}button.g{background:#2b3560;color:#fff}
.tag{padding:2px 8px;border-radius:99px;font-size:12px}.new{background:#7a2b2b}.investigating{background:#7a5b1b}.fixed{background:#1f6b3a}.wontfix{background:#444}
.two{display:grid;grid-template-columns:repeat(auto-fit,minmax(300px,1fr));gap:14px}pre{white-space:pre-wrap;word-break:break-word;font-size:12px;max-height:420px;overflow:auto;background:#0d1226;padding:10px;border-radius:8px}
.row{display:flex;gap:8px;margin-bottom:8px;flex-wrap:wrap}.row input{flex:1;min-width:140px}.sw{width:46px;height:30px;padding:0;border:0;background:none}
.hide{display:none}.small{color:#a9a58f;font-size:12px}
</style></head><body>
<header><h1>🕎 30 Minutes of Chanukah — admin</h1><nav id="nav"></nav></header><main id="main"></main>
<script>
var TABS=["Overview","Devices","Reports","Releases","Music","Themes"],cur="Overview";
var $=function(i){return document.getElementById(i)};
function esc(t){var d=document.createElement("div");d.textContent=t==null?"":String(t);return d.innerHTML}
function api(p,body){return fetch("/admin/api/"+p,body?{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify(body)}:{}).then(function(r){return r.json()})}
function nav(){$("nav").innerHTML=TABS.map(function(t){return '<button class="'+(t==cur?"on":"")+'" onclick="go(\\''+t+'\\')">'+t+'</button>'}).join("")}
function go(t){cur=t;nav();({Overview:overview,Devices:devices,Reports:reports,Releases:releases,Music:music,Themes:themes})[t]()}
function table(rows,cols){return '<table><tr>'+cols.map(function(c){return '<th>'+c[0]+'</th>'}).join("")+'</tr>'+rows.map(function(r){return '<tr>'+cols.map(function(c){return '<td>'+esc(typeof c[1]=="function"?c[1](r):r[c[1]])+'</td>'}).join("")+'</tr>'}).join("")+'</table>'}
function card(n,l){return '<div class="card"><b>'+esc(n==null?0:n)+'</b><span>'+l+'</span></div>'}
function overview(){api("summary").then(function(d){var t=d.totals,l=d.logs;
$("main").innerHTML='<div class="cards">'+card(t.devices,"devices")+card(t.active_1d,"active today")+card(t.active_7d,"active 7 days")+card(t.opens,"app opens")+card(t.started,"sessions started")+card(t.completed,"sessions completed")+card(t.lockouts,"lock-outs")+card(t.emergencies,"emergency dials")+card(l.new_,"new reports")+'</div>'
+'<div class="two"><div class="box"><h2>Android versions</h2>'+table(d.os,[["OS","k"],["Devices","n"]])+'</div><div class="box"><h2>Phones</h2>'+table(d.models,[["Model","k"],["Devices","n"]])+'</div><div class="box"><h2>App versions</h2>'+table(d.versions,[["Version","k"],["Devices","n"]])+'</div><div class="box"><h2>Most played (last 5 min music)</h2>'+table(d.topTracks,[["Track","k"],["Plays","n"]])+'</div></div>'
+'<div class="box"><h2>Recently played</h2>'+table(d.recentPlays,[["When (UTC)","at"],["Track","title"],["Phone","model"]])+'</div><p class="small">Devices counts phones that opened the app at least once (Android doesn\\'t tell us about downloads that were never opened).</p>'})}
function devices(){api("devices").then(function(d){$("main").innerHTML='<div class="box"><h2>Devices ('+d.length+')</h2>'+table(d,[["Phone",function(r){return (r.manufacturer||"")+" "+(r.model||"")}],["Name","device_name"],["ID",function(r){return r.id.slice(0,8)}],["Android","os"],["App","app_version"],["Language","locale"],["Opens","opens"],["Started","sessions_started"],["Completed","sessions_completed"],["Lock-outs","lockouts"],["Emergency","emergencies"],["Songs","plays"],["First seen","first_seen"],["Last seen","last_seen"]])+'</div><div class="box"><h2>Group a device</h2><p class="small">Groups (e.g. "beta") get their own updates and feature flags. Use the full ID from the table: '+d.map(function(r){return esc(r.id)}).join(" , ")+'</p><div class="row"><input id="gid" placeholder="device id"><input id="ggrp" placeholder="group (empty = none)"><button class="b" onclick="setGrp()">Save group</button></div></div>'})}
function setGrp(){api("device",{id:$("gid").value.trim(),grp:$("ggrp").value.trim()}).then(function(){alert("Saved");devices()})}
function reports(){api("logs").then(function(d){$("main").innerHTML='<div class="box"><h2>Diagnostic reports ('+d.length+')</h2><table><tr><th>#</th><th>Received</th><th>From</th><th>Phone</th><th>App</th><th>Crash</th><th>Status</th><th>Fixed in</th><th>Note</th></tr>'+d.map(function(r){return '<tr class="click" onclick="openLog('+r.id+')"><td>'+r.id+'</td><td>'+esc(r.received_at)+'</td><td>'+esc(r.name)+'</td><td>'+esc(r.device)+'</td><td>'+esc(r.version)+'</td><td>'+(r.crashed?"yes":"")+'</td><td><span class="tag '+esc(r.status)+'">'+esc(r.status)+'</span></td><td>'+esc(r.fixed_in)+'</td><td>'+esc((r.note||"").slice(0,60))+'</td></tr>'}).join("")+'</table></div><div id="detail"></div>'})}
function openLog(id){api("log?id="+id).then(function(r){$("detail").innerHTML='<div class="box"><h2>Report #'+r.id+' — '+esc(r.name)+' — '+esc(r.device)+'</h2><div class="row"><select id="st">'+["new","investigating","fixed","wontfix"].map(function(s){return '<option'+(s==r.status?" selected":"")+'>'+s+'</option>'}).join("")+'</select><input id="fx" placeholder="fixed in version (e.g. 1.3.1)" value="'+esc(r.fixed_in)+'"><input id="nt" placeholder="note" value="'+esc(r.note)+'" style="flex:3"><button class="b" onclick="saveLog('+r.id+')">Save</button></div><pre>'+esc(r.body)+'</pre></div>';$("detail").scrollIntoView()})}
function saveLog(id){api("log/status",{id:id,status:$("st").value,fixed_in:$("fx").value,note:$("nt").value}).then(reports)}
var RL=[],FL={};
function releases(){api("releases").then(function(r){RL=r;return api("config")}).then(function(c){FL=c.flags||{};drawReleases()})}
function drawReleases(){$("main").innerHTML='<div class="box"><h2>Updates for specific people</h2><p class="small">Upload the APK to Google Drive (NOT in the public releases folder), share it as "anyone with the link", and paste the link here. Target: <b>device:&lt;id&gt;</b>, <b>group:&lt;name&gt;</b>, <b>model:&lt;text&gt;</b> (e.g. model:Pixel) or <b>all</b>. The phone must be on an older version code. Turn a release off (or delete it) to stop offering it.</p><div class="row"><input id="rv" placeholder="version name e.g. 1.3.3-beta"><input id="rc" placeholder="version code e.g. 9" style="max-width:130px"><input id="rf" placeholder="Drive link or file id" style="flex:2"><input id="rt" placeholder="target e.g. group:beta"><input id="rn" placeholder="note (shown to the user)" style="flex:2"><button class="b" onclick="addRel()">Add</button></div>'+
'<table><tr><th>#</th><th>Version</th><th>Code</th><th>Target</th><th>Note</th><th>Active</th><th></th></tr>'+RL.map(function(r){return '<tr><td>'+r.id+'</td><td>'+esc(r.version_name)+'</td><td>'+r.version_code+'</td><td>'+esc(r.target)+'</td><td>'+esc(r.notes)+'</td><td>'+(r.active?"yes":"no")+'</td><td><button class="b g" onclick="relAct(\\'toggle\\','+r.id+')">On/off</button> <button class="b g" onclick="relAct(\\'delete\\','+r.id+')">Delete</button></td></tr>'}).join("")+'</table></div>'+
'<div class="box"><h2>Feature flags per group</h2><p class="small">JSON. "*" applies to everyone. Available flag: <b>autoLog</b> (the app sends a diagnostic report by itself when a session starts and ends).</p><textarea id="fl" rows="6" style="width:100%">'+esc(JSON.stringify(FL,null,1))+'</textarea><div class="row"><button class="b" onclick="saveFlags()">Save flags</button></div></div>'}
function addRel(){api("release",{action:"add",version_name:$("rv").value,version_code:$("rc").value,file:$("rf").value,target:$("rt").value,notes:$("rn").value}).then(function(r){if(r.error)alert(r.error);releases()})}
function relAct(a,id){api("release",{action:a,id:id}).then(releases)}
function saveFlags(){var v;try{v=JSON.parse($("fl").value)}catch(e){alert("Not valid JSON");return}api("config",{key:"flags",value:v}).then(function(){alert("Saved");releases()})}
var PL=[],TH=[],ACT="";
function loadCfg(cb){api("config").then(function(c){PL=c.playlist;TH=c.themes;ACT=c.active_theme;cb()})}
function music(){loadCfg(function(){drawMusic()})}
function drawMusic(){$("main").innerHTML='<div class="box"><h2>Playlist for the last 5 minutes</h2><p class="small">Direct https links to audio files or radio streams. Leave it empty to use the built-in Hasidic/Jewish radio stream. Phones pick up changes the next time they open the app.</p><div id="pl"></div><div class="row"><button class="b g" onclick="addSong()">+ Add song</button><button class="b" onclick="saveMusic()">Save playlist</button></div></div>';
$("pl").innerHTML=PL.map(function(p,i){return '<div class="row"><input value="'+esc(p.title)+'" placeholder="Title" oninput="PL['+i+'].title=this.value"><input value="'+esc(p.url)+'" placeholder="https://..." oninput="PL['+i+'].url=this.value" style="flex:3"><button class="b g" onclick="PL.splice('+i+',1);drawMusic()">✕</button></div>'}).join("")}
function addSong(){PL.push({title:"",url:""});drawMusic()}
function saveMusic(){var ok=PL.filter(function(p){return /^https:\\/\\//.test(p.url)});api("config",{key:"playlist",value:ok}).then(function(){alert("Saved ("+ok.length+" songs)");music()})}
var KEYS=[["skyTop","Sky top","#050818"],["skyMid","Sky middle","#101A40"],["skyBottom","Sky bottom","#2B1B33"],["star","Stars","#FFFFFF"],["flameOuter","Flame outer","#FF8A1C"],["flameMid","Flame middle","#FFD25A"],["metalDark","Menorah dark","#B8862B"],["metalLight","Menorah light","#F7D77B"]];
function themes(){loadCfg(drawThemes)}
function drawThemes(){$("main").innerHTML='<div class="box"><h2>Themes</h2><p class="small">The active theme is applied to the sky and the menorah the next time a phone opens the app. "Default" is the original look.</p><div class="row"><label><input type="radio" name="act" '+(ACT==""?"checked":"")+' onchange="setAct(\\'\\')"> Default</label></div>'+TH.map(function(t,i){return '<div class="box" style="background:#0d1226"><div class="row"><label><input type="radio" name="act" '+(ACT==t.name?"checked":"")+' onchange="setAct('+i+')"> active</label><input value="'+esc(t.name)+'" oninput="TH['+i+'].name=this.value" placeholder="Theme name"><button class="b g" onclick="TH.splice('+i+',1);drawThemes()">Delete</button></div><div class="row">'+KEYS.map(function(k){return '<label class="small">'+k[1]+'<br><input type="color" class="sw" value="'+esc(t.colors[k[0]]||k[2])+'" oninput="TH['+i+'].colors.'+k[0]+'=this.value"></label>'}).join("")+'</div></div>'}).join("")+'<div class="row"><button class="b g" onclick="addTheme()">+ New theme</button><button class="b" onclick="saveThemes()">Save themes</button></div></div>'}
function addTheme(){var c={};KEYS.forEach(function(k){c[k[0]]=k[2]});TH.push({name:"Theme "+(TH.length+1),colors:c});drawThemes()}
function setAct(i){ACT=i===""?"":TH[i].name}
function saveThemes(){api("config",{key:"themes",value:TH}).then(function(){return api("config",{key:"active_theme",value:ACT})}).then(function(){alert("Saved");themes()})}
go("Overview");
</script></body></html>`;
