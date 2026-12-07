// Receives logs from the "30 Minutes of Chanukah" app and stores them in D1 (binding name: DB).
export default {
  async fetch(req, env) {
    if (req.method !== "POST") return new Response("ok");
    const body = (await req.text()).slice(0, 200000);
    if (body.length < 20) return new Response("empty", { status: 400 });
    const dev = (body.match(/^Device: (.*)$/m) || [])[1] || "";
    const ver = (body.match(/^Chanukah30 (\S+)/m) || [])[1] || "";
    const crashed = /CRASH in thread|FATAL EXCEPTION/.test(body) ? 1 : 0;
    await env.DB.prepare("INSERT INTO logs (device, version, crashed, body) VALUES (?,?,?,?)")
      .bind(dev, ver, crashed, body).run();
    return new Response("saved");
  },
};
