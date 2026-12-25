import assert from "node:assert/strict";
import { once } from "node:events";
import { test } from "node:test";
import { createSarvam } from "./sarvam.mjs";
import { createGateway, validateRecording } from "./server.mjs";

const mocked = async () => Response.json({});
const reply = (result) => Response.json({ choices: [{
  finish_reason: "stop", message: { content: JSON.stringify(result) }
}] });
const wav = Buffer.alloc(46);
wav.write("RIFF");
wav.writeUInt32LE(38, 4);
wav.write("WAVEfmt ", 8);
wav.writeUInt32LE(16, 16);
wav.writeUInt16LE(1, 20);
wav.writeUInt16LE(1, 22);
wav.writeUInt32LE(22050, 24);
wav.writeUInt32LE(44100, 28);
wav.writeUInt16LE(2, 32);
wav.writeUInt16LE(16, 34);
wav.write("data", 36);
wav.writeUInt32LE(2, 40);

test("Saaras multipart sends the recording and requests Telugu transcription", async () => {
  const bytes = Buffer.from([1, 2, 3]);
  const api = createSarvam("test-placeholder", async (url, request) => {
    assert.equal(url, "https://api.sarvam.ai/speech-to-text");
    assert.equal(request.headers["api-subscription-key"], "test-placeholder");
    assert.equal(request.body.get("model"), "saaras:v4");
    assert.equal(request.body.get("language_code"), "te-IN");
    assert.equal(request.body.get("mode"), "transcribe");
    const file = request.body.get("file");
    assert.equal(file.type, "audio/mp4");
    assert.deepEqual(Buffer.from(await file.arrayBuffer()), bytes);
    return Response.json({ transcript: "అమ్మా, ఎలా ఉన్నావు?" });
  });
  assert.equal(await api.transcribe(bytes), "అమ్మా, ఎలా ఉన్నావు?");
});

test("Bulbul v3 sends Telugu text and decodes its WAV response", async () => {
  const api = createSarvam("test-placeholder", async (url, request) => {
    assert.equal(url, "https://api.sarvam.ai/text-to-speech");
    assert.deepEqual(JSON.parse(request.body), {
      model: "bulbul:v3", text: "నమస్కారం", language_code: "te-IN", speaker: "shubh", output_audio_codec: "wav"
    });
    return Response.json({ audios: [wav.toString("base64")] });
  });
  assert.deepEqual(await api.speak("నమస్కారం"), wav);
});

test("Chat V2 selects the requested model and separates task instructions from untrusted input", async () => {
  const responses = [
    { text: "రేపు 5 గంటలకు ఫోన్ చేయి." },
    { text: "రేపటి కుటుంబ కాల్" },
    { flags: ["payment", "urgency", "payment"] },
    { flags: [] }
  ];
  const api = createSarvam("test-placeholder", async (url, request) => {
    assert.equal(url, "https://api.sarvam.ai/v2/chat/completions");
    const body = JSON.parse(request.body);
    assert.equal(body.model, "sarvam-105b");
    assert.deepEqual(body.response_format, { type: "json_object" });
    assert.equal(body.messages[0].role, "system");
    assert.deepEqual(body.messages[1], { role: "user", content: "కుటుంబ సందేశం" });
    return reply(responses.shift());
  });
  assert.equal(await api.complete("cleanup", "కుటుంబ సందేశం"), "రేపు 5 గంటలకు ఫోన్ చేయి.");
  assert.equal(await api.complete("title", "కుటుంబ సందేశం"), "రేపటి కుటుంబ కాల్");
  assert.deepEqual(await api.complete("mosam", "కుటుంబ సందేశం"), ["payment", "urgency"]);
  assert.deepEqual(await api.complete("mosam", "కుటుంబ సందేశం"), []);
});

const operations = [
  client => client.transcribe(Buffer.from([1])),
  client => client.speak("నమస్కారం"),
  client => client.complete("mosam", "నమస్కారం")
];

for (const [status, code] of [[401, "provider_auth"], [403, "provider_auth"], [429, "provider_rate_limit"]]) {
  test("all adapters map HTTP " + status, async () => {
    const api = createSarvam("test-placeholder", async () => new Response(null, { status }));
    for (const invoke of operations) await assert.rejects(invoke(api), { code });
  });
}

test("all adapters fail on timeout without retrying", async () => {
  let attempts = 0;
  const api = createSarvam("test-placeholder", async (_, { signal }) => {
    attempts++;
    return new Promise((_, reject) => {
      const timer = setTimeout(() => reject(Error("mock did not time out")), 1000);
      signal.addEventListener("abort", () => { clearTimeout(timer); reject(signal.reason); }, { once: true });
    });
  }, 5);
  for (const invoke of operations) await assert.rejects(invoke(api), { code: "provider_timeout" });
  assert.equal(attempts, operations.length);
});

test("all adapters reject invalid provider payloads and Mosam rejects a safety verdict", async () => {
  const api = createSarvam("test-placeholder", mocked);
  for (const invoke of operations) await assert.rejects(invoke(api), { code: "invalid_provider_response" });
  const invalid = createSarvam("test-placeholder", async () => reply({ flags: ["safe"] }));
  await assert.rejects(invalid.complete("mosam", "test"), { code: "invalid_provider_response" });
});

test("invalid audio is rejected before provider contact", async () => {
  await assert.rejects(validateRecording(Buffer.from("invalid")), { status: 400 });
});

test("gateway requires session auth, validates body and enforces its request budget", async t => {
  const token = "a".repeat(64);
  const expired = "b".repeat(64);
  let calls = 0;
  const server = createGateway({
    sarvam: { async complete() { calls++; return []; } },
    sessions: [{ token, expiresAt: Date.now() + 60_000 }, { token: expired, expiresAt: Date.now() - 100 }],
    maxRequests: 1
  });
  server.listen(0, "127.0.0.1");
  t.after(() => server.close());
  await once(server, "listening");
  const origin = "http://127.0.0.1:" + server.address().port;
  const post = (session, body, path = "mosam", contentType = "application/json") =>
    fetch(origin + "/" + path, {
      method: "POST",
      headers: { authorization: "Bearer " + session, "content-type": contentType },
      body
    });
  assert.equal((await post("bad", "{}")).status, 401);
  assert.equal((await post(expired, "{}")).status, 401);
  assert.equal((await post(token, "{}", "unknown")).status, 404);
  assert.equal((await post(token, "{}")).status, 400);
  assert.equal((await post(token, "incorrect audio", "transcribe", "audio/mp4")).status, 400);
  assert.equal((await post(token, JSON.stringify({ text: "a".repeat(17_000) }))).status, 413);
  assert.equal(calls, 0);
  const response = await post(token, JSON.stringify({ text: "synthetic test message" }));
  assert.equal(response.status, 200);
  assert.deepEqual(await response.json(), { flags: [] });
  assert.equal((await post(token, JSON.stringify({ text: "another message" }))).status, 429);
  assert.equal(calls, 1);
});
