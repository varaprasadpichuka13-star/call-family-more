import { createServer } from "node:http";
import { createHash } from "node:crypto";
import { execFile } from "node:child_process";
import { fileURLToPath } from "node:url";
import { resolve } from "node:path";
import { createSarvam, maxAudioBytes, maxText, ServiceError } from "./sarvam.mjs";

const tasks = new Set(["cleanup", "title", "mosam"]);
const digest = value => createHash("sha256").update(value).digest("hex");
const fail = (status, code) => { throw new ServiceError(status, code); };

export async function validateRecording(bytes) {
  if (bytes.length < 12 || bytes.toString("ascii", 4, 8) !== "ftyp") fail(400, "invalid_audio");
  const metadata = await new Promise((resolve, reject) => {
    const probe = execFile("ffprobe", [
      "-v", "error", "-protocol_whitelist", "pipe", "-f", "mov", "-enable_drefs", "0",
      "-show_entries", "stream=codec_name,codec_type,duration:format=duration", "-of", "json", "pipe:0"
    ], { timeout: 4000, maxBuffer: 64 * 1024, windowsHide: true }, (error, stdout) => {
      if (error?.code === "ENOENT") reject(new ServiceError(503, "audio_validation_unavailable"));
      else if (error) reject(new ServiceError(400, "invalid_audio"));
      else {
        try { resolve(JSON.parse(stdout)); }
        catch { reject(new ServiceError(400, "invalid_audio")); }
      }
    });
    probe.stdin.on("error", () => {});
    probe.stdin.end(bytes);
  });
  const tracks = metadata.streams ?? [];
  const durations = [Number(tracks[0]?.duration), Number(metadata.format?.duration)];
  if (tracks.length !== 1 || tracks[0].codec_type !== "audio" || tracks[0].codec_name !== "aac" ||
      durations.some(value => !Number.isFinite(value) || value < 0.3 || value > 30)) {
    fail(400, "invalid_audio");
  }
}

async function readBody(request, limit) {
  let size = 0;
  const chunks = [];
  for await (const chunk of request.iterator({ destroyOnReturn: false })) {
    size += chunk.length;
    if (size > limit) fail(413, "request_too_large");
    chunks.push(chunk);
  }
  return Buffer.concat(chunks);
}

function textInput(bytes) {
  let value;
  try { value = JSON.parse(bytes.toString("utf8"))?.text; }
  catch { fail(400, "invalid_text"); }
  if (typeof value !== "string" || !value.trim() || value.length > maxText) fail(400, "invalid_text");
  return value.trim();
}

export function createGateway({ sarvam, sessions, validateAudio = validateRecording, perMinute = 12, maxRequests = 100 }) {
  const users = new Map(sessions.map(({ token, expiresAt }) => [
    digest(token), { expiresAt, times: [], total: 0, busy: false }
  ]));
  let active = 0;
  let total = 0;
  const server = createServer(async (req, res) => {
    res.setHeader("cache-control", "no-store");
    const send = (status, body, type = "application/json") => {
      res.writeHead(status, { "content-type": type, "x-content-type-options": "nosniff" });
      res.end(type === "application/json" ? JSON.stringify(body) : body);
    };
    let session;
    try {
      const route = req.url;
      const task = route?.slice(1);
      const audio = route === "/transcribe";
      if (req.method !== "POST" || (!audio && route !== "/speak" && !tasks.has(task))) fail(404, "not_found");
      const bearer = /^Bearer ([a-f0-9]{64})$/.exec(req.headers.authorization ?? "");
      const now = Date.now();
      const user = bearer && users.get(digest(bearer[1]));
      if (!user || user.expiresAt <= now) fail(401, "session_required");
      user.times = user.times.filter(time => now - time < 60_000);
      if (user.busy || active >= 4 || user.times.length >= perMinute ||
          user.total >= maxRequests || total >= maxRequests) fail(429, "gateway_rate_limit");
      const contentType = req.headers["content-type"]?.split(";")[0];
      if (contentType !== (audio ? "audio/mp4" : "application/json")) fail(415, "invalid_content_type");
      const limit = audio ? maxAudioBytes : 16 * 1024;
      if (Number(req.headers["content-length"]) > limit) fail(413, "request_too_large");

      session = user;
      session.busy = true;
      session.times.push(now);
      active++;
      const bytes = await readBody(req, limit);
      if (audio) {
        await validateAudio(bytes);
      }
      const text = audio ? undefined : textInput(bytes);
      if (Date.now() >= session.expiresAt) fail(401, "session_required");
      if (total >= maxRequests) fail(429, "gateway_rate_limit");
      session.total++;
      total++;

      if (audio) send(200, { text: await sarvam.transcribe(bytes) });
      else if (route === "/speak") send(200, await sarvam.speak(text), "audio/wav");
      else {
        const result = await sarvam.complete(task, text);
        send(200, task === "mosam" ? { flags: result } : { text: result });
      }
    } catch (error) {
      const typed = error instanceof ServiceError;
      if (!req.complete) res.setHeader("connection", "close");
      send(typed ? error.status : 500, { code: typed ? error.code : "gateway_error" });
    } finally {
      if (session) {
        session.busy = false;
        active--;
      }
    }
  });
  server.requestTimeout = 12_000;
  server.headersTimeout = 6_000;
  server.timeout = 32_000;
  server.maxConnections = 32;
  return server;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === resolve(process.argv[1])) {
  const { SARVAM_API_KEY, CLOSE_SESSIONS_JSON, CLOSE_ENABLE_LIVE } = process.env;
  if (CLOSE_ENABLE_LIVE !== "true" || !SARVAM_API_KEY || !CLOSE_SESSIONS_JSON) {
    throw new Error("Live gateway is disabled. Configure the server environment before starting it.");
  }
  const sessions = JSON.parse(CLOSE_SESSIONS_JSON);
  if (!Array.isArray(sessions) || sessions.length < 1 || sessions.length > 50 ||
      sessions.some(session => !session || !/^[a-f0-9]{64}$/.test(session.token) ||
        !Number.isSafeInteger(session.expiresAt) || session.expiresAt <= Date.now())) {
    throw new Error("Provide one to fifty valid, expiring gateway sessions.");
  }
  createGateway({ sarvam: createSarvam(SARVAM_API_KEY), sessions }).listen(8787, "127.0.0.1", () => {
    console.log("Close gateway listening on loopback port 8787");
  });
}
