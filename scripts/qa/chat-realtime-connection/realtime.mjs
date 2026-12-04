// Realtime half of the chat-realtime-connection QA (constitution rule 55). Speaks STOMP 1.2
// over Node's built-in WebSocket, which accepts handshake headers. Run through qa.sh.
import { writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const { BASE_URL, ANA, BRUNO, FABIO, GUSTAVO, CONV_ANA, CONV_BRUNO } = process.env;
const WS_URL = `${BASE_URL.replace(/^http/, 'ws')}/api/ws`;
const QUEUE = '/user/queue/conversation-events';
const LEGACY_TOPIC = `/topic/conversations/${CONV_ANA}`;
const QUIET_MS = 1500;
const HEARTBEAT = '10000,10000';
let passed = 0;

function fail(id, expected, observed) {
  console.error(`FAIL | ${id} | expected: ${expected} | observed: ${observed}`);
  process.exit(1);
}

function pass(id, scenario, expected) {
  passed += 1;
  console.log(`| ${id} | ${scenario} | ${expected} | PASS |`);
}

function parseFrames(data) {
  return String(data)
    .split('\0')
    .filter((raw) => raw.trim() !== '')
    .map((raw) => {
      const [head, ...rest] = raw.replace(/^\n+/, '').split('\n\n');
      const [command, ...headerLines] = head.split('\n');
      const headers = Object.fromEntries(headerLines.map((line) => line.split(/:(.*)/s).slice(0, 2)));
      return { command, headers, body: rest.join('\n\n') };
    });
}

function frame(command, headers = {}, body = '') {
  const lines = Object.entries(headers).map(([key, value]) => `${key}:${value}`);
  return `${command}\n${lines.join('\n')}\n\n${body}\0`;
}

function handshake(token) {
  return new Promise((resolve) => {
    const headers = token ? { Authorization: `Bearer ${token}` } : {};
    const ws = new WebSocket(WS_URL, { headers });
    ws.onopen = () => resolve({ ok: true, ws });
    ws.onerror = () => resolve({ ok: false });
  });
}

async function connect(token, heartbeat = HEARTBEAT) {
  const { ok, ws } = await handshake(token);
  if (!ok) fail('connect', 'handshake accepted', 'refused');
  const session = { ws, frames: [], closed: false };
  ws.onmessage = (event) => session.frames.push(...parseFrames(event.data));
  ws.onclose = () => { session.closed = true; };
  ws.send(frame('CONNECT', { 'accept-version': '1.2', host: 'localhost', 'heart-beat': heartbeat }));
  await waitFor(session, (f) => f.command === 'CONNECTED', 3000, 'CONNECTED');
  return session;
}

function waitFor(session, predicate, timeoutMs, label) {
  return new Promise((resolve, reject) => {
    const started = Date.now();
    const timer = setInterval(() => {
      const found = session.frames.find(predicate);
      if (found) {
        clearInterval(timer);
        resolve(found);
      } else if (Date.now() - started > timeoutMs) {
        clearInterval(timer);
        reject(new Error(`no ${label} within ${timeoutMs}ms`));
      }
    }, 20);
  });
}

async function nothingArrives(session, predicate) {
  await new Promise((resolve) => setTimeout(resolve, QUIET_MS));
  return !session.frames.some(predicate);
}

function subscribe(session, destination, id) {
  session.ws.send(frame('SUBSCRIBE', { id, destination }));
}

const uidOf = (jwt) => JSON.parse(Buffer.from(jwt.split('.')[1], 'base64url').toString()).uid;
const settle = () => new Promise((resolve) => setTimeout(resolve, 300));

async function postMessage(token, conversation, body) {
  const response = await fetch(`${BASE_URL}/api/conversations/${conversation}/messages`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ body }),
  });
  return { status: response.status, json: response.status === 201 ? await response.json() : null };
}

const isMessage = (f) => f.command === 'MESSAGE';
const isError = (f) => f.command === 'ERROR';
const eventOf = (f) => JSON.parse(f.body);
const eventsOf = (session) => session.frames.filter(isMessage).map(eventOf);

console.log('| id | scenario | expected | result |');
console.log('|---|---|---|---|');

const anonymous = await handshake(null);
if (anonymous.ok) fail('R1', 'handshake refused', 'accepted');
pass('R1', 'handshake without a token is refused (HTTP 401)', 'refused');

const forged = await handshake('not-a-jwt');
if (forged.ok) fail('R2', 'handshake refused', 'accepted');
pass('R2', 'handshake with an invalid token is refused', 'refused');

const driver = await connect(FABIO);
const connected = driver.frames.find((f) => f.command === 'CONNECTED');
if (connected.headers['heart-beat'] !== HEARTBEAT) fail('R3', `heart-beat:${HEARTBEAT}`, connected.headers['heart-beat']);
pass('R3', 'CONNECTED negotiates 10-second heartbeats in both directions', `heart-beat:${HEARTBEAT}`);

const client = await connect(ANA);
const otherClient = await connect(BRUNO);
const stranger = await connect(GUSTAVO);
subscribe(driver, QUEUE, 'driver-queue');
subscribe(client, QUEUE, 'client-queue');
subscribe(otherClient, QUEUE, 'other-client-queue');
subscribe(stranger, QUEUE, 'stranger-queue');
const legacy = await connect(FABIO);
subscribe(legacy, LEGACY_TOPIC, 'legacy-topic');
await settle();

const sent = await postMessage(ANA, CONV_ANA, 'Saio às 7h, pode ser?');
if (sent.status !== 201) fail('R4', 'REST 201', sent.status);
const delivered = await waitFor(driver, isMessage, 3000, 'MESSAGE').catch((e) => fail('R4', 'MESSAGE', e.message));
const event = eventOf(delivered);
if (event.conversationToken !== CONV_ANA || event.message.token !== sent.json.token
  || event.message.sender !== 'CLIENT' || event.message.sentAt !== sent.json.sentAt
  || event.message.body !== 'Saio às 7h, pode ser?') {
  fail('R4', JSON.stringify(sent.json), delivered.body);
}
pass('R4', "the driver receives the event on their queue: conversation token + the REST message", 'MESSAGE');

await waitFor(client, isMessage, 3000, 'MESSAGE').catch((e) => fail('R5', 'MESSAGE', e.message));
pass('R5', 'the sender receives the event of the message they sent', 'MESSAGE');

const legacyDelivery = await waitFor(legacy, isMessage, 3000, 'MESSAGE').catch((e) => fail('R6', 'MESSAGE', e.message));
const legacyPayload = eventOf(legacyDelivery);
if (legacyPayload.token !== sent.json.token || 'message' in legacyPayload) fail('R6', 'the bare message', legacyDelivery.body);
pass('R6', 'the legacy topic still gets the same message in its old shape', 'MESSAGE');

if (!(await nothingArrives(otherClient, isMessage))) fail('R7', 'no event', 'event leaked to a client of another conversation');
if (eventsOf(stranger).length !== 0) fail('R7', 'no event', 'event leaked to an unrelated driver');
pass('R7', "users who are not parties receive nothing on their own queue", 'no event');

const second = await postMessage(BRUNO, CONV_BRUNO, 'Bom dia!');
if (second.status !== 201) fail('R8', 'REST 201', second.status);
await waitFor(driver, (f) => isMessage(f) && eventOf(f).conversationToken === CONV_BRUNO, 3000, 'MESSAGE')
  .catch((e) => fail('R8', 'MESSAGE', e.message));
const tokens = eventsOf(driver).map((e) => e.conversationToken);
if (!tokens.includes(CONV_ANA) || !tokens.includes(CONV_BRUNO)) fail('R8', 'both conversations', tokens.join(','));
pass('R8', 'one subscription receives the events of two different conversations', 'MESSAGE x2');

driver.frames.length = 0;
legacy.frames.length = 0;
const rejected = await postMessage(ANA, CONV_ANA, '   ');
if (rejected.status !== 400) fail('R9', 'REST 400', rejected.status);
const forbidden = await postMessage(GUSTAVO, CONV_ANA, 'intruso');
if (forbidden.status !== 403) fail('R9', 'REST 403', forbidden.status);
if (!(await nothingArrives(driver, isMessage)) || legacy.frames.some(isMessage)) fail('R9', 'no event', 'event published');
pass('R9', 'a rejected or forbidden send publishes nothing, on the queue or the topic', 'no event');

for (const [id, who, destination, scenario] of [
  ['R10', FABIO, `/user/${uidOf(ANA)}/queue/conversation-events`, "another user's queue by name"],
  ['R11', FABIO, '/queue/conversation-events', 'the queue without the /user prefix'],
  ['R12', FABIO, '/user/queue/other', 'another queue under /user'],
  ['R13', FABIO, '/user/queue/conversation-events/extra', 'a nested path under the queue'],
  ['R14', FABIO, '/topic/anything', 'a topic outside the conversations'],
  ['R15', FABIO, '/topic/conversations/*', 'a wildcard destination'],
  ['R16', BRUNO, LEGACY_TOPIC, "the legacy topic of a conversation they are not part of"],
]) {
  const session = await connect(who);
  subscribe(session, destination, `${id}-sub`);
  await waitFor(session, isError, 3000, 'ERROR').catch((e) => fail(id, 'ERROR frame', e.message));
  pass(id, `subscribing to ${scenario} is rejected`, 'ERROR');
  session.ws.close();
}

const spoofer = await connect(ANA);
const listener = await connect(FABIO);
subscribe(listener, QUEUE, 'listener-queue');
await settle();
spoofer.ws.send(frame('SEND', { destination: QUEUE, 'content-type': 'application/json' },
  JSON.stringify({ conversationToken: CONV_ANA, message: { body: 'spoofed' } })));
await waitFor(spoofer, isError, 3000, 'ERROR').catch((e) => fail('R17', 'ERROR frame', e.message));
if (!(await nothingArrives(listener, isMessage))) fail('R17', 'no event', 'spoofed event delivered');
pass('R17', 'a SEND frame is rejected and nothing reaches the queue', 'ERROR');

const silent = await connect(ANA);
const silentStart = Date.now();
await new Promise((resolve) => {
  const timer = setInterval(() => {
    if (silent.closed || Date.now() - silentStart > 60000) {
      clearInterval(timer);
      resolve();
    }
  }, 500);
});
if (!silent.closed) fail('R18', 'connection closed by the server within 60s', 'still open');
pass('R18', `a client that sends no heartbeat is disconnected by the server (after ${Math.round((Date.now() - silentStart) / 1000)}s)`, 'closed');

const keepalive = await connect(ANA);
const beat = setInterval(() => keepalive.ws.send('\n'), 10000);
await new Promise((resolve) => setTimeout(resolve, 45000));
clearInterval(beat);
if (keepalive.closed) fail('R19', 'connection kept open for 45s by heartbeats', 'closed');
pass('R19', 'a client that sends a heartbeat every 10s stays connected for 45s', 'open');

for (const session of [driver, client, otherClient, stranger, legacy, spoofer, listener, keepalive]) session.ws.close();
writeFileSync(join(tmpdir(), 'chat-realtime-connection.count'), String(passed));
console.log(`realtime: ${passed} passed`);
process.exit(0);
