#!/usr/bin/env node
/*
 * Поддельный телевизор с ADB по TCP — для проверки логики приложения без ТВ.
 * Реализует ровно тот кусок протокола, который нужен: CNXN/AUTH, OPEN "shell,v2,raw:...",
 * WRTE с пакетами shell v2, CLSE. Состояние живёт в памяти.
 *
 *   node test/mock-adb-server.js 5599
 *
 * Служебные команды, чтобы менять состояние из тестов:
 *   mock reset | mock break <pkg> | mock nobreak | mock state
 */
'use strict';
const net = require('net');

const CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
      OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;

const PORT = parseInt(process.argv[2] || '5599', 10);

const INITIAL = {
  all: [
    'com.google.android.apps.tv.launcherx',
    'com.google.android.tungsten.setupwraith',
    'com.google.android.gms',
    'com.google.android.tvrecommendations',
    'com.google.android.feedback',
    'com.google.android.partnersetup',
    'com.google.android.videos',
    'com.google.android.music',
    'com.google.android.youtube.tv',
    'com.google.android.katniss',
    'org.example.player'
  ],
  third: ['org.example.player'],
  homecand: ['com.google.android.apps.tv.launcherx', 'com.google.android.tungsten.setupwraith'],
  disabled: [],
  pref: null,
  settings: {},
  broken: null
};

let S = JSON.parse(JSON.stringify(INITIAL));
function reset() { S = JSON.parse(JSON.stringify(INITIAL)); }

function header(cmd, a0, a1, len) {
  const b = Buffer.alloc(24);
  b.writeUInt32LE(cmd >>> 0, 0);
  b.writeUInt32LE(a0 >>> 0, 4);
  b.writeUInt32LE(a1 >>> 0, 8);
  b.writeUInt32LE(len >>> 0, 12);
  b.writeUInt32LE(0, 16);
  b.writeUInt32LE((cmd ^ 0xffffffff) >>> 0, 20);
  return b;
}

function packet(cmd, a0, a1, payload) {
  payload = payload || Buffer.alloc(0);
  return Buffer.concat([header(cmd, a0, a1, payload.length), payload]);
}

function shellPacket(id, data) {
  data = Buffer.isBuffer(data) ? data : Buffer.from(data || '', 'utf8');
  const h = Buffer.alloc(5);
  h.writeUInt8(id, 0);
  h.writeInt32LE(data.length, 1);
  return Buffer.concat([h, data]);
}

function enabledCands() {
  return S.homecand.filter(p => S.all.includes(p) && !S.disabled.includes(p));
}
function isBroken() {
  return S.broken && S.disabled.includes(S.broken);
}

function shell(cmd) {
  cmd = String(cmd || '').trim();

  if (cmd.startsWith('mock ')) {
    const a = cmd.slice(5).trim();
    if (a === 'reset') { reset(); return { out: 'ok\n' }; }
    if (a === 'nobreak') { S.broken = null; return { out: 'ok\n' }; }
    if (a.startsWith('break ')) { S.broken = a.slice(6).trim(); return { out: 'ok\n' }; }
    if (a === 'state') { return { out: JSON.stringify(S) + '\n' }; }
    if (a.startsWith('addhome ')) {
      const p = a.slice(8).trim();
      if (!S.all.includes(p)) S.all.push(p);
      if (!S.third.includes(p)) S.third.push(p);
      if (!S.homecand.includes(p)) S.homecand.push(p);
      return { out: 'ok\n' };
    }
    if (a === 'ignorepref') { S.ignorePref = true; return { out: 'ok\n' }; }
    if (a === 'obeypref') { S.ignorePref = false; return { out: 'ok\n' }; }
    return { out: 'mock: неизвестно\n', code: 1 };
  }

  if (cmd.startsWith('echo ')) return { out: cmd.slice(5) + '\n' };

  if (cmd === 'getprop ro.product.model') return { out: '50 SMART TV AX PRO\n' };
  if (cmd === 'getprop ro.product.manufacturer') return { out: 'Haier\n' };
  if (cmd === 'getprop ro.build.version.release') return { out: '11\n' };
  if (cmd === 'getprop ro.build.version.sdk') return { out: '30\n' };
  if (cmd === 'getprop ro.build.display.id') return { out: 'RTT0.211009.001\n' };

  if (cmd === 'pm list packages') return { out: S.all.map(p => 'package:' + p).join('\n') + '\n' };
  if (cmd === 'pm list packages -3') return { out: S.third.map(p => 'package:' + p).join('\n') + '\n' };
  if (cmd === 'pm list packages -d') return { out: S.disabled.map(p => 'package:' + p).join('\n') + '\n' };

  if (cmd.startsWith('pm disable-user --user 0 ')) {
    const p = cmd.split(' ').pop();
    if (!S.disabled.includes(p)) S.disabled.push(p);
    return { out: 'Package ' + p + ' new state: disabled-user\n' };
  }
  if (cmd.startsWith('pm enable ')) {
    const p = cmd.slice('pm enable '.length).trim();
    S.disabled = S.disabled.filter(x => x !== p);
    return { out: 'Package ' + p + ' new state: enabled\n' };
  }

  if (cmd.startsWith('cmd package query-activities')) {
    if (isBroken()) return { out: 'No activities found\n' };
    const cands = enabledCands();
    if (!cands.length) return { out: 'No activities found\n' };
    let out = '';
    cands.forEach((p, i) => {
      out += '  Activity #' + (i + 1) + ':\n';
      out += '    priority=0 preferredOrder=0 match=0x108000 specificIndex=-1\n';
      out += '    ' + p + '/.MainActivity\n';
    });
    return { out };
  }

  if (cmd.startsWith('cmd package resolve-activity')) {
    if (isBroken()) return { out: 'No activity found\n' };
    const cands = enabledCands();
    if (!S.ignorePref && S.pref && cands.includes(S.pref)) return { out: S.pref + '/.MainActivity\n' };
    if (cands.length) return { out: cands[0] + '/.MainActivity\n' };
    return { out: 'No activity found\n' };
  }

  if (cmd.startsWith('cmd package set-home-activity ')) {
    const comp = cmd.slice('cmd package set-home-activity '.length).trim();
    S.pref = comp.split('/')[0];
    return { out: '\n' };
  }

  if (cmd.startsWith('settings put global ')) {
    const rest = cmd.slice('settings put global '.length);
    const i = rest.indexOf(' ');
    S.settings[rest.slice(0, i)] = rest.slice(i + 1);
    return { out: '\n' };
  }
  if (cmd.startsWith('settings get global ')) {
    const k = cmd.slice('settings get global '.length).trim();
    return { out: (S.settings[k] === undefined ? 'null' : S.settings[k]) + '\n' };
  }

  if (cmd.startsWith('am start')) {
    return { out: 'Starting: Intent { act=android.intent.action.MAIN }\nStatus: ok\nActivity: x/.MainActivity\n' };
  }

  return { out: '' };
}

net.createServer(sock => {
  let buf = Buffer.alloc(0);
  const streams = new Map(); // host localId -> device localId
  const pending = new Map(); // host localId -> {size, got} для exec-установки

  sock.write(packet(CNXN, 0x01000001, 4096, Buffer.from('device::ro.product.name=mock;ro.product.model=mock;ro.product.device=mock;features=shell_v2,cmd')));

  function sendShell(localId, remoteId, res) {
    const chunks = [];
    const out = Buffer.from(res.out || '', 'utf8');
    const err = Buffer.from(res.err || '', 'utf8');
    for (let i = 0; i < out.length; i += 2000) chunks.push(shellPacket(1, out.subarray(i, i + 2000)));
    for (let i = 0; i < err.length; i += 2000) chunks.push(shellPacket(2, err.subarray(i, i + 2000)));
    chunks.push(shellPacket(3, Buffer.from([(res.code || 0) & 0xff])));
    const payload = Buffer.concat(chunks);
    for (let i = 0; i < payload.length; i += 3000) {
      sock.write(packet(WRTE, remoteId, localId, payload.subarray(i, i + 3000)));
    }
    sock.write(packet(CLSE, remoteId, localId, Buffer.alloc(0)));
  }

  sock.on('data', data => {
    buf = Buffer.concat([buf, data]);
    while (buf.length >= 24) {
      const cmd = buf.readUInt32LE(0);
      const a0 = buf.readUInt32LE(4);
      const a1 = buf.readUInt32LE(8);
      const len = buf.readUInt32LE(12);
      if (buf.length < 24 + len) break;
      const payload = buf.subarray(24, 24 + len);
      buf = buf.subarray(24 + len);

      if (cmd === CNXN) {
        sock.write(packet(CNXN, 0x01000001, 4096, Buffer.from('device::ro.product.name=mock;ro.product.model=mock;ro.product.device=mock;features=shell_v2,cmd')));
      } else if (cmd === AUTH) {
        sock.write(packet(CNXN, 0x01000001, 4096, Buffer.from('device::ro.product.name=mock;ro.product.model=mock;ro.product.device=mock;features=shell_v2,cmd')));
      } else if (cmd === OPEN) {
        const dest = payload.toString('utf8').replace(/\0+$/, '');
        const localId = (a0 >>> 0) + 1; // id, который выдаёт устройство
        streams.set(a0 >>> 0, localId);
        sock.write(packet(OKAY, localId, a0 >>> 0, Buffer.alloc(0)));
        if (dest.startsWith('shell,v2,raw:')) {
          const command = dest.slice('shell,v2,raw:'.length);
          const res = shell(command);
          setTimeout(() => sendShell(a0 >>> 0, localId, res), 5);
        } else if (dest.startsWith('exec:')) {
          const line = dest.slice(5).trim();
          const m = /-S\s+(\d+)/.exec(line);
          pending.set(a0 >>> 0, { size: m ? parseInt(m[1], 10) : 0, got: 0 });
        } else {
          sock.write(packet(CLSE, localId, a0 >>> 0, Buffer.alloc(0)));
        }
      } else if (cmd === WRTE) {
        // устройство принимает stdin от хоста: так dadb передаёт APK при установке
        const p = pending.get(a0 >>> 0);
        if (p) {
          p.got += len;
          if (p.got >= p.size) {
            const lp = 'ru.hometv.launcher';
            if (!S.all.includes(lp)) S.all.push(lp);
            if (!S.third.includes(lp)) S.third.push(lp);
            if (!S.homecand.includes(lp)) S.homecand.push(lp);
            pending.delete(a0 >>> 0);
            sock.write(packet(WRTE, a1, a0, Buffer.from('Success\n')));
            sock.write(packet(CLSE, a1, a0, Buffer.alloc(0)));
          }
        }
      } else if (cmd === CLSE) {
        streams.delete(a0 >>> 0);
      }
    }
  });

  sock.on('error', () => {});
}).listen(PORT, '127.0.0.1', () => {
  console.log('mock adb слушает 127.0.0.1:' + PORT);
});
