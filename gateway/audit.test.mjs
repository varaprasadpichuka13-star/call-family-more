import { test } from "node:test";
import assert from "node:assert/strict";
import { once } from "node:events";
import { execFileSync } from "node:child_process";
import { createGateway, validateRecording } from "./server.mjs";
import { createSarvam, ServiceError } from "./sarvam.mjs";

async function harness(t, options) {
  const token = "b".repeat(64);
  const server = createGateway({ sessions: [{ token, expiresAt: Date.now()+60000 }], ...options });
  server.listen(0,"127.0.0.1");
  t.after(() => server.close());
  await once(server,"listening");
  return (path,body,type="application/json") => fetch("http://127.0.0.1:"+server.address().port+path,{
    method:"POST", body, headers: {authorization:"Bearer "+token,"content-type":type}
  });
}

test("provider failure frees the session but spends exactly one attempt", async t => {
  let calls=0;
  const post=await harness(t,{ maxRequests:2, sarvam:{ async complete() {
    if (++calls===1) throw new ServiceError(504,"provider_timeout");
    return "ok";
  }}});
  const request=()=>post("/title",JSON.stringify({text:"fixture"}));
  assert.equal((await request()).status,504);
  assert.deepEqual(await (await request()).json(), {text:"ok"});
  assert.equal((await request()).status,429);
  assert.equal(calls,2);
});

test("concurrent action on a busy session never reaches the provider",async t=>{
  const started=Promise.withResolvers(), finish=Promise.withResolvers();
  let calls=0;
  const post=await harness(t,{sarvam:{async speak(){
    calls++; started.resolve(); return finish.promise;
  }}});
  const request=()=>post("/speak",JSON.stringify({text:"fixture"}));
  const first=request();
  await started.promise;
  try { assert.equal((await request()).status,429); }
  finally { finish.resolve(Buffer.from("fixture")); }
  assert.equal((await first).headers.get("content-type"),"audio/wav");
  assert.equal(calls,1);
});

test("Telugu length boundary, bad content type and malformed text",async t=>{
  let calls=0;
  const post=await harness(t,{sarvam:{async complete(task,text){ calls++; return text; }}});
  assert.equal((await post("/cleanup","{}","text/plain")).status,415);
  for (const body of ["{", '{"text":false}', JSON.stringify({text:"అ".repeat(2001)})]) {
    assert.equal((await post("/cleanup",body)).status,400);
  }
  const input={text:"అ".repeat(2000)};
  assert.deepEqual(await (await post("/cleanup",JSON.stringify(input))).json(),input);
  assert.equal(calls,1);
});

test("billing rejection is mapped without automatic retry or raw provider text",async()=>{
  let attempts=0;
  const client=createSarvam("fixture",async()=>{ attempts++; return new Response("internal",{status:402}); });
  await assert.rejects(client.complete("cleanup","fixture"),{status:503,message:"provider_billing"});
  assert.equal(attempts,1);
});

test("real ffprobe checks synthetic AAC durations before transcription",async()=>{
  const audio=seconds=>execFileSync("ffmpeg",["-loglevel","error","-f","lavfi","-i","anullsrc=r=16000:cl=mono","-t",String(seconds),"-c:a","aac","-movflags","frag_keyframe+empty_moov","-f","mp4","pipe:1"],{windowsHide:true,timeout:10000});
  await validateRecording(audio(1));
  for (const seconds of [0.1,31]) await assert.rejects(validateRecording(audio(seconds)),{code:"invalid_audio"});
});
