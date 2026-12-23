/**
 * English Club SMKN 3 Pekanbaru — backend absensi & poin (Google Apps Script).
 * File ini DITEMPEL di editor Apps Script pada spreadsheet (bukan di GitHub Pages).
 * Panduan lengkap: SETUP.md
 *
 * Yang dilakukan script ini:
 * - Menyiapkan tab Attendance, Activity_Log, dan Rules (kalau belum ada).
 * - Menerima kiriman poin dari admin.html (merit / pengurangan).
 * - Menulis log + menghitung ulang Total_Points, Grade, Status_Label di tab Members.
 */

const ADMIN_TOKEN = "GANTI-TOKEN-INI"; // token lama (kompatibilitas); login utama pakai email + password
const ADMIN_EMAIL = "endixardian@gmail.com"; // email admin
const ADMIN_PASSWORD = "GANTI-PASSWORD-ADMIN"; // WAJIB diganti sebelum deploy
const ADMIN_NAME = "Admin";
const SCRIPT_VERSION = "1.3.0"; // ganti saat update, untuk cek versi yang aktif lewat ?action=ping
const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000; // sesi login berlaku 30 hari
const LOGIN_MAX_ATTEMPTS = 5; // jumlah salah password sebelum dikunci
const LOGIN_LOCK_MS = 5 * 60 * 1000; // lama kunci: 5 menit
const LOGIN_GUARD_KEY = "login_guard"; // kunci status percobaan login di ScriptProperties
const RECENT_ENTRIES_LIMIT = 40; // jumlah entri terbaru untuk fitur koreksi/undo di admin
const TZ = "Asia/Jakarta";
const MIN_ATTENDANCE_SESSIONS = 21; // 85% dari 24 sesi

const MEMBERS_SHEET = "Members";
const ATTENDANCE_SHEET = "Attendance";
const ACTIVITY_SHEET = "Activity_Log";
const RULES_SHEET = "Rules";

const ATT_HEADERS = ["Timestamp", "Date", "Member_ID", "Status", "Rule_ID", "Points", "Note", "Recorded_By"];
const ACT_HEADERS = ["Date", "Member_ID", "Category", "Rule_ID", "Points", "Notes", "Recorded_By"];
const RULES_HEADERS = ["Rule_ID", "Type", "Category", "Label", "Points"];

// Aturan default. Bisa diubah langsung di tab Rules setelah setup.
const DEFAULT_RULES = [
  ["M01", "Merit", "Attendance", "On Time Attendance", 10],
  ["M02", "Merit", "Attendance", "Late Attendance", 5],
  ["M03", "Merit", "Activity", "1st Place Game Winner", 20],
  ["M04", "Merit", "Activity", "Active Speaking / Debate", 15],
  ["M05", "Merit", "Activity", "Storytelling / Vocab Challenge", 15],
  ["M06", "Merit", "Activity", "Volunteer / Ice Breaking", 10],
  ["D01", "Deduction", "Discipline", "Absen tanpa kabar (alpha)", -10],
  ["D02", "Deduction", "Discipline", "Keluar lebih awal / tidak ikut sampai selesai", -5],
  ["D03", "Deduction", "Discipline", "Tidak mengerjakan tugas", -5],
  ["D04", "Deduction", "Discipline", "Melanggar aturan / mengganggu sesi", -10]
];

/** Jalankan fungsi ini sekali dari editor Apps Script untuk membuat tab + memberi izin. */
function setup() {
  ensureSetup_();
}

/* ============================ HTTP ============================ */

function doGet(e) {
  try {
    const p = (e && e.parameter) || {};
    const action = String(p.action || "").trim();
    const ss = SpreadsheetApp.getActiveSpreadsheet();

    if (action === "ping") return json_({ ok: true, service: "english-club", version: SCRIPT_VERSION });

    // Riwayat poin untuk halaman leaderboard (data ini memang publik di CSV).
    if (action === "logs") {
      ensureSetup_();
      return json_({
        ok: true,
        attendance: readAttendanceLogs_(ss),
        activity: readActivityLogs_(ss)
      });
    }

    const email = sessionEmail_(p.token);
    if (!email) return json_({ ok: false, error: "Sesi tidak valid. Silakan masuk lagi." });

    ensureSetup_();

    if (action === "me") return json_({ ok: true, email: email });
    if (action === "rules") return json_({ ok: true, rules: readRules_(ss) });
    if (action === "members") return json_({ ok: true, members: readMembers_(ss) });
    if (action === "history") return json_({ ok: true, entries: readRecentEntries_(ss) });
    return json_({ ok: false, error: "Aksi tidak dikenal." });
  } catch (err) {
    return json_({ ok: false, error: "Server error: " + err.message });
  }
}

function doPost(e) {
  try {
    let body = {};
    try {
      body = JSON.parse((e && e.postData && e.postData.contents) || "{}");
    } catch (parseErr) {
      return json_({ ok: false, error: "Format data tidak valid." });
    }

    const action = String(body.action || "").trim();
    if (action === "login") {
      const lock = LockService.getScriptLock();
      lock.waitLock(15000);
      try {
        return json_(login_(body));
      } finally {
        lock.releaseLock();
      }
    }

    const email = sessionEmail_(body.token);
    if (!email) return json_({ ok: false, error: "Sesi tidak valid. Silakan masuk lagi." });

    if (action === "logout") return json_(logout_(body.token));
    if (action !== "addScore" && action !== "deleteScore") {
      return json_({ ok: false, error: "Aksi tidak dikenal." });
    }

    const lock = LockService.getScriptLock();
    lock.waitLock(15000);
    try {
      return json_(action === "addScore" ? addScore_(body) : deleteScore_(body));
    } finally {
      lock.releaseLock();
    }
  } catch (err) {
    return json_({ ok: false, error: "Gagal menyimpan: " + err.message });
  }
}

function json_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

/* ============================ SESI LOGIN ============================ */

function login_(body) {
  const email = String(body.email || "").trim().toLowerCase();
  const password = String(body.password || "");
  const props = PropertiesService.getScriptProperties();
  const now = Date.now();
  const guard = readLoginGuard_(props);

  // Masih terkunci: tolak semua percobaan, termasuk password yang benar.
  if (guard.lockedUntil > now) {
    const waitSec = Math.ceil((guard.lockedUntil - now) / 1000);
    return { ok: false, error: "Terlalu banyak percobaan login. Coba lagi dalam " + waitText_(waitSec) + "." };
  }
  // Kunci sudah lewat: mulai hitungan dari nol.
  if (guard.lockedUntil > 0) {
    guard.failures = 0;
    guard.lockedUntil = 0;
  }

  const valid = !!ADMIN_EMAIL && !!ADMIN_PASSWORD &&
    email === ADMIN_EMAIL.toLowerCase() && password === ADMIN_PASSWORD;
  if (!valid) {
    guard.failures += 1;
    if (guard.failures >= LOGIN_MAX_ATTEMPTS) {
      guard.failures = 0;
      guard.lockedUntil = now + LOGIN_LOCK_MS;
      saveLoginGuard_(props, guard);
      return { ok: false, error: "Terlalu banyak percobaan login. Coba lagi dalam " + waitText_(Math.ceil(LOGIN_LOCK_MS / 1000)) + "." };
    }
    saveLoginGuard_(props, guard);
    return { ok: false, error: "Email atau password salah. Sisa percobaan: " + (LOGIN_MAX_ATTEMPTS - guard.failures) + "." };
  }

  props.deleteProperty(LOGIN_GUARD_KEY);
  const token = createSession_(ADMIN_EMAIL.toLowerCase());
  return { ok: true, token: token, email: ADMIN_EMAIL.toLowerCase(), expiresIn: Math.floor(SESSION_TTL_MS / 1000) };
}

function readLoginGuard_(props) {
  const guard = { failures: 0, lockedUntil: 0 };
  try {
    const raw = props.getProperty(LOGIN_GUARD_KEY);
    if (raw) {
      const p = JSON.parse(raw);
      if (p && typeof p.failures === "number" && p.failures > 0) guard.failures = Math.floor(p.failures);
      if (p && typeof p.lockedUntil === "number" && p.lockedUntil > 0) guard.lockedUntil = p.lockedUntil;
    }
  } catch (err) {
    // Data rusak: anggap belum ada percobaan gagal.
  }
  return guard;
}

function saveLoginGuard_(props, guard) {
  props.setProperty(LOGIN_GUARD_KEY, JSON.stringify(guard));
}

function waitText_(sec) {
  const s = Math.max(1, Math.ceil(Number(sec) || 0));
  if (s >= 60) return Math.ceil(s / 60) + " menit";
  return s + " detik";
}

function logout_(token) {
  if (token && token !== ADMIN_TOKEN) {
    PropertiesService.getScriptProperties().deleteProperty("sess_" + token);
  }
  return { ok: true };
}

function createSession_(email) {
  const props = PropertiesService.getScriptProperties();
  cleanupSessions_(props);
  const token = Utilities.getUuid().replace(/-/g, "") + Utilities.getUuid().replace(/-/g, "");
  props.setProperty("sess_" + token, JSON.stringify({ email: email, exp: Date.now() + SESSION_TTL_MS }));
  return token;
}

function sessionEmail_(token) {
  const t = String(token || "").trim();
  if (!t) return "";
  if (t === ADMIN_TOKEN) return ADMIN_EMAIL.toLowerCase();
  const props = PropertiesService.getScriptProperties();
  const raw = props.getProperty("sess_" + t);
  if (!raw) return "";
  try {
    const s = JSON.parse(raw);
    if (!s || !s.exp || s.exp < Date.now()) {
      props.deleteProperty("sess_" + t);
      return "";
    }
    return String(s.email || ADMIN_EMAIL).toLowerCase();
  } catch (err) {
    props.deleteProperty("sess_" + t);
    return "";
  }
}

function cleanupSessions_(props) {
  const all = props.getProperties();
  const now = Date.now();
  Object.keys(all).forEach(function (k) {
    if (k.indexOf("sess_") !== 0) return;
    try {
      const s = JSON.parse(all[k]);
      if (!s || !s.exp || s.exp < now) props.deleteProperty(k);
    } catch (err) {
      props.deleteProperty(k);
    }
  });
}

/* ============================ SETUP ============================ */

function ensureSetup_() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();

  let rules = ss.getSheetByName(RULES_SHEET);
  if (!rules) rules = ss.insertSheet(RULES_SHEET);
  if (rules.getLastRow() === 0) {
    rules.getRange(1, 1, 1, RULES_HEADERS.length).setValues([RULES_HEADERS]);
    rules.getRange(2, 1, DEFAULT_RULES.length, RULES_HEADERS.length).setValues(DEFAULT_RULES);
    rules.setFrozenRows(1);
  }

  // Tab Attendance lama (header beda, masih kosong) diselaraskan dengan header script.
  let att = ss.getSheetByName(ATTENDANCE_SHEET);
  if (!att) att = ss.insertSheet(ATTENDANCE_SHEET);
  if (att.getLastRow() <= 1) {
    att.clear();
    att.getRange(1, 1, 1, ATT_HEADERS.length).setValues([ATT_HEADERS]);
    att.setFrozenRows(1);
  }

  // Sama untuk tab Activity_Log lama yang masih kosong.
  let act = ss.getSheetByName(ACTIVITY_SHEET);
  if (!act) act = ss.insertSheet(ACTIVITY_SHEET);
  if (act.getLastRow() <= 1) {
    act.clear();
    act.getRange(1, 1, 1, ACT_HEADERS.length).setValues([ACT_HEADERS]);
    act.setFrozenRows(1);
  }
}

/* ============================ BACA DATA ============================ */

// Sheets mengubah teks tanggal/jam menjadi objek Date saat dibaca ulang.
// Dua helper ini menormalkannya kembali ke format teks yang dipakai script + halaman web.
// Pengecekan dilakukan dua cara (toString tag + parse string) supaya aman di runtime Apps Script.
function asDate_(v) {
  if (v && Object.prototype.toString.call(v) === "[object Date]") {
    const t = v.getTime();
    if (!isNaN(t)) return v;
  }
  return null;
}

function dateKey_(v) {
  const d = asDate_(v);
  if (d) return Utilities.formatDate(d, TZ, "yyyy-MM-dd");
  const s = String(v || "").trim();
  const m = s.match(/^(\d{4}-\d{2}-\d{2})/);
  if (m) return m[1];
  const parsed = new Date(s);
  if (!isNaN(parsed.getTime())) return Utilities.formatDate(parsed, TZ, "yyyy-MM-dd");
  return s;
}

function stampStr_(v) {
  const d = asDate_(v);
  if (d) return Utilities.formatDate(d, TZ, "yyyy-MM-dd HH:mm");
  const s = String(v || "").trim();
  if (/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}/.test(s)) return s.slice(0, 16);
  const parsed = new Date(s);
  if (!isNaN(parsed.getTime())) return Utilities.formatDate(parsed, TZ, "yyyy-MM-dd HH:mm");
  return s;
}

function headerIndex_(row) {
  const idx = {};
  for (let i = 0; i < row.length; i++) idx[String(row[i]).trim()] = i;
  return idx;
}

function readRules_(ss) {
  const sh = ss.getSheetByName(RULES_SHEET);
  const values = sh.getDataRange().getValues();
  const out = [];
  for (let i = 1; i < values.length; i++) {
    const r = values[i];
    if (!r[0]) continue;
    out.push({
      id: String(r[0]).trim(),
      type: String(r[1]).trim(),
      category: String(r[2]).trim(),
      label: String(r[3]).trim(),
      points: Number(r[4]) || 0
    });
  }
  return out;
}

function memberFromRow_(r, col) {
  return {
    id: String(r[col["Member_ID"]] || "").trim(),
    name: String(r[col["Full_Name"]] || "").trim(),
    className: String(r[col["Class"]] || "").trim(),
    nis: String(r[col["NIS"]] || "").trim(),
    totalAttendance: Number(r[col["Total_Attendance"]]) || 0,
    attendancePoints: Number(r[col["Attendance_Points"]]) || 0,
    bonusPoints: Number(r[col["Bonus_Points"]]) || 0,
    totalPoints: Number(r[col["Total_Points"]]) || 0,
    grade: String(r[col["Grade"]] || "").trim(),
    statusLabel: String(r[col["Status_Label"]] || "").trim()
  };
}

function readMembers_(ss) {
  const sh = ss.getSheetByName(MEMBERS_SHEET);
  const values = sh.getDataRange().getValues();
  const col = headerIndex_(values[0]);
  const out = [];
  for (let i = 1; i < values.length; i++) {
    const id = String(values[i][col["Member_ID"]] || "").trim();
    if (!id) continue;
    out.push(memberFromRow_(values[i], col));
  }
  return out;
}

function findMemberRow_(ss, memberId) {
  const sh = ss.getSheetByName(MEMBERS_SHEET);
  const values = sh.getDataRange().getValues();
  const col = headerIndex_(values[0]);
  const target = String(memberId || "").toUpperCase();
  for (let i = 1; i < values.length; i++) {
    const id = String(values[i][col["Member_ID"]] || "").trim();
    if (id.toUpperCase() === target) {
      return { sheet: sh, rowIndex: i + 1, col: col, member: memberFromRow_(values[i], col) };
    }
  }
  return null;
}

function readAttendanceLogs_(ss) {
  const sh = ss.getSheetByName(ATTENDANCE_SHEET);
  const values = sh.getDataRange().getValues();
  const c = headerIndex_(values[0]);
  const out = [];
  for (let i = 1; i < values.length; i++) {
    const r = values[i];
    if (!r[c["Member_ID"]]) continue;
    out.push({
      Member_ID: String(r[c["Member_ID"]] || "").trim(),
      Status: String(r[c["Status"]] || "").trim(),
      Timestamp: stampStr_(r[c["Timestamp"]]),
      Points: Number(r[c["Points"]]) || 0
    });
  }
  return out;
}

function readActivityLogs_(ss) {
  const sh = ss.getSheetByName(ACTIVITY_SHEET);
  const values = sh.getDataRange().getValues();
  const c = headerIndex_(values[0]);
  const out = [];
  for (let i = 1; i < values.length; i++) {
    const r = values[i];
    if (!r[c["Member_ID"]]) continue;
    out.push({
      Member_ID: String(r[c["Member_ID"]] || "").trim(),
      Category: String(r[c["Category"]] || "").trim(),
      Notes: String(r[c["Notes"]] || "").trim(),
      Date: dateKey_(r[c["Date"]]),
      Points: Number(r[c["Points"]]) || 0
    });
  }
  return out;
}

/* ============================ KOREKSI / UNDO POIN ============================ */

/** Daftar entri terbaru dari Attendance dan Activity_Log, terbaru dulu. */
function readRecentEntries_(ss) {
  const names = {};
  readMembers_(ss).forEach(function (m) {
    names[m.id.toUpperCase()] = m.name;
  });

  const entries = [];

  const attSh = ss.getSheetByName(ATTENDANCE_SHEET);
  if (attSh && attSh.getLastRow() > 1) {
    const values = attSh.getDataRange().getValues();
    const c = headerIndex_(values[0]);
    for (let i = 1; i < values.length; i++) {
      const r = values[i];
      const id = String(r[c["Member_ID"]] || "").trim().toUpperCase();
      if (!id) continue;
      entries.push({
        type: "attendance",
        row: i + 1,
        memberId: id,
        memberName: names[id] || "",
        ruleId: String(r[c["Rule_ID"]] || "").trim(),
        label: String(r[c["Status"]] || "").trim(),
        points: Number(r[c["Points"]]) || 0,
        note: String(r[c["Note"]] || "").trim(),
        timestamp: stampStr_(r[c["Timestamp"]]),
        recordedBy: String(r[c["Recorded_By"]] || "").trim()
      });
    }
  }

  const actSh = ss.getSheetByName(ACTIVITY_SHEET);
  if (actSh && actSh.getLastRow() > 1) {
    const values = actSh.getDataRange().getValues();
    const c = headerIndex_(values[0]);
    for (let i = 1; i < values.length; i++) {
      const r = values[i];
      const id = String(r[c["Member_ID"]] || "").trim().toUpperCase();
      if (!id) continue;
      entries.push({
        type: "activity",
        row: i + 1,
        memberId: id,
        memberName: names[id] || "",
        ruleId: String(r[c["Rule_ID"]] || "").trim(),
        label: String(r[c["Category"]] || "").trim(),
        points: Number(r[c["Points"]]) || 0,
        note: String(r[c["Notes"]] || "").trim(),
        timestamp: dateKey_(r[c["Date"]]),
        recordedBy: String(r[c["Recorded_By"]] || "").trim()
      });
    }
  }

  entries.sort(function (a, b) {
    if (a.timestamp !== b.timestamp) return a.timestamp < b.timestamp ? 1 : -1;
    return b.row - a.row;
  });
  return entries.slice(0, RECENT_ENTRIES_LIMIT);
}

/** Hapus satu baris log, lalu hitung ulang total anggota dari kedua sheet log. */
function deleteScore_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  ensureSetup_();

  const rawId = String(body.memberId || "").trim();
  const idMatch = rawId.match(/EC-\d+/i);
  const memberId = (idMatch ? idMatch[0] : rawId).toUpperCase();
  const type = String(body.type || "").trim().toLowerCase();
  const row = parseInt(body.row, 10);
  const ruleId = String(body.ruleId || "").trim().toUpperCase();

  if (!memberId) return { ok: false, error: "Member ID kosong." };
  if (type !== "attendance" && type !== "activity") return { ok: false, error: "Jenis entri tidak dikenal." };
  if (!row || row < 2) return { ok: false, error: "Nomor baris tidak valid." };

  const found = findMemberRow_(ss, memberId);
  if (!found) return { ok: false, error: "Anggota tidak ditemukan: " + memberId };

  const sheetName = type === "attendance" ? ATTENDANCE_SHEET : ACTIVITY_SHEET;
  const sh = ss.getSheetByName(sheetName);
  if (!sh || row > sh.getLastRow()) {
    return { ok: false, error: "Entri tidak ditemukan. Muat ulang riwayat." };
  }

  const values = sh.getDataRange().getValues();
  const r = values[row - 1];
  if (!r) {
    return { ok: false, error: "Entri tidak ditemukan. Muat ulang riwayat." };
  }
  const c = headerIndex_(values[0]);
  const rowMember = String(r[c["Member_ID"]] || "").trim().toUpperCase();
  const rowRule = String(r[c["Rule_ID"]] || "").trim().toUpperCase();
  if (rowMember !== memberId || (ruleId && rowRule !== ruleId)) {
    return { ok: false, error: "Data di baris itu sudah berubah. Muat ulang riwayat." };
  }

  const isAttendance = type === "attendance";
  const removed = {
    date: isAttendance ? dateKey_(r[c["Date"]]) : dateKey_(r[c["Date"]]),
    timestamp: isAttendance ? stampStr_(r[c["Timestamp"]]) : dateKey_(r[c["Date"]]),
    memberId: memberId,
    memberName: found.member.name,
    ruleId: rowRule,
    label: String(r[c[isAttendance ? "Status" : "Category"]] || "").trim(),
    points: Number(r[c["Points"]]) || 0,
    note: String(r[c[isAttendance ? "Note" : "Notes"]] || "").trim()
  };

  sh.deleteRow(row);

  const counts = recalcCounts_(ss, memberId);
  const newTotal = Math.max(0, counts.attPts + counts.bonus);
  const g = computeGrade_(counts.att, newTotal, counts.attPts, counts.bonus);

  const m = found.member;
  const mc = found.col;
  const mr = found.rowIndex;
  found.sheet.getRange(mr, mc["Total_Attendance"] + 1).setValue(counts.att);
  found.sheet.getRange(mr, mc["Attendance_Points"] + 1).setValue(counts.attPts);
  found.sheet.getRange(mr, mc["Bonus_Points"] + 1).setValue(counts.bonus);
  found.sheet.getRange(mr, mc["Total_Points"] + 1).setValue(newTotal);
  found.sheet.getRange(mr, mc["Grade"] + 1).setValue(g.grade);
  found.sheet.getRange(mr, mc["Status_Label"] + 1).setValue(g.label);

  return {
    ok: true,
    message: "Entri dibatalkan: " + removed.label + " (" + (removed.points > 0 ? "+" : "") + removed.points + ").",
    removed: removed,
    totalBefore: m.totalPoints,
    totalAfter: newTotal,
    member: {
      id: memberId,
      name: m.name,
      className: m.className,
      nis: m.nis,
      totalAttendance: counts.att,
      attendancePoints: counts.attPts,
      bonusPoints: counts.bonus,
      totalPoints: newTotal,
      grade: g.grade,
      statusLabel: g.label
    }
  };
}

/** Hitung ulang kehadiran dan poin anggota langsung dari tab Attendance dan Activity_Log. */
function recalcCounts_(ss, memberId) {
  const target = String(memberId || "").toUpperCase();
  let att = 0;
  let attPts = 0;
  let bonus = 0;

  const attSh = ss.getSheetByName(ATTENDANCE_SHEET);
  if (attSh && attSh.getLastRow() > 1) {
    const values = attSh.getDataRange().getValues();
    const c = headerIndex_(values[0]);
    for (let i = 1; i < values.length; i++) {
      const r = values[i];
      if (String(r[c["Member_ID"]] || "").trim().toUpperCase() !== target) continue;
      att += 1;
      attPts += Number(r[c["Points"]]) || 0;
    }
  }

  const actSh = ss.getSheetByName(ACTIVITY_SHEET);
  if (actSh && actSh.getLastRow() > 1) {
    const values = actSh.getDataRange().getValues();
    const c = headerIndex_(values[0]);
    for (let i = 1; i < values.length; i++) {
      const r = values[i];
      if (String(r[c["Member_ID"]] || "").trim().toUpperCase() !== target) continue;
      bonus += Number(r[c["Points"]]) || 0;
    }
  }

  return { att: att, attPts: attPts, bonus: bonus };
}

/* ============================ HITUNG GRADE ============================ */

/**
 * Grade sama dengan aturan di index.html.
 * - Anggota baru (0 hadir, 0 poin, belum ada aktivitas) = "-".
 * - Total poin mentok di 0 (lihat addScore_); grade F tetap dipakai kalau ada log pengurangan.
 */
function computeGrade_(att, pts, attPts, bonusPts) {
  const a = Number(att) || 0;
  const p = Number(pts) || 0;
  const ap = Number(attPts) || 0;
  const bp = Number(bonusPts) || 0;

  if (a === 0 && p === 0 && ap === 0 && bp === 0) return { grade: "-", label: "New" };
  if (p >= 250 && a >= MIN_ATTENDANCE_SESSIONS) return { grade: "A", label: "Outstanding" };
  if (p >= 250) return { grade: "B", label: "High Score (Attendance < 85%)" };
  if (p >= 180) return { grade: "B", label: "Very Good" };
  if (p >= 110) return { grade: "C", label: "Good / Active" };
  if (p >= 50) return { grade: "D", label: "Needs Improvement" };
  return { grade: "F", label: "At Risk" };
}

/* ============================ SIMPAN POIN ============================ */

function addScore_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  ensureSetup_();

  const rawId = String(body.memberId || "").trim();
  const idMatch = rawId.match(/EC-\d+/i);
  const memberId = (idMatch ? idMatch[0] : rawId).toUpperCase();
  const ruleId = String(body.ruleId || "").trim();
  const note = String(body.note || "").trim().slice(0, 200);

  if (!memberId) return { ok: false, error: "Member ID kosong." };

  const rule = readRules_(ss).filter(r => r.id.toUpperCase() === ruleId.toUpperCase())[0];
  if (!rule) return { ok: false, error: "Aturan tidak ditemukan: " + ruleId };
  if (!rule.points) return { ok: false, error: "Poin aturan tidak valid." };

  const found = findMemberRow_(ss, memberId);
  if (!found) return { ok: false, error: "Anggota tidak ditemukan: " + memberId };

  const now = new Date();
  const today = Utilities.formatDate(now, TZ, "yyyy-MM-dd");
  const stamp = Utilities.formatDate(now, TZ, "yyyy-MM-dd HH:mm");
  const isAttendance = rule.category.toLowerCase() === "attendance";

  const attSheet = ss.getSheetByName(ATTENDANCE_SHEET);
  const actSheet = ss.getSheetByName(ACTIVITY_SHEET);

  // Cek duplikat di hari yang sama.
  if (isAttendance) {
    const attValues = attSheet.getDataRange().getValues();
    const ac = headerIndex_(attValues[0]);
    for (let i = 1; i < attValues.length; i++) {
      const r = attValues[i];
      if (String(r[ac["Member_ID"]] || "").trim().toUpperCase() === memberId &&
          dateKey_(r[ac["Date"]]) === today) {
        return { ok: false, error: "Kehadiran " + found.member.name + " sudah dicatat hari ini." };
      }
    }
  } else {
    const actValues = actSheet.getDataRange().getValues();
    const cc = headerIndex_(actValues[0]);
    for (let i = 1; i < actValues.length; i++) {
      const r = actValues[i];
      if (String(r[cc["Member_ID"]] || "").trim().toUpperCase() === memberId &&
          String(r[cc["Rule_ID"]] || "").trim().toUpperCase() === rule.id.toUpperCase() &&
          dateKey_(r[cc["Date"]]) === today) {
        return {
          ok: false,
          error: "Aturan \"" + rule.label + "\" untuk " + found.member.name + " sudah dicatat hari ini."
        };
      }
    }
  }

  const m = found.member;
  let newAttendance = m.totalAttendance;
  let newAttPts = m.attendancePoints;
  let newBonus = m.bonusPoints;

  if (isAttendance) {
    attSheet.appendRow([stamp, today, memberId, rule.label, rule.id, rule.points, note, ADMIN_NAME]);
    newAttendance += 1;
    newAttPts += rule.points;
  } else {
    actSheet.appendRow([today, memberId, rule.label, rule.id, rule.points, note, ADMIN_NAME]);
    newBonus += rule.points;
  }

  const newTotal = Math.max(0, newAttPts + newBonus); // total poin mentok di 0
  const g = computeGrade_(newAttendance, newTotal, newAttPts, newBonus);

  const c = found.col;
  const row = found.rowIndex;
  found.sheet.getRange(row, c["Total_Attendance"] + 1).setValue(newAttendance);
  found.sheet.getRange(row, c["Attendance_Points"] + 1).setValue(newAttPts);
  found.sheet.getRange(row, c["Bonus_Points"] + 1).setValue(newBonus);
  found.sheet.getRange(row, c["Total_Points"] + 1).setValue(newTotal);
  found.sheet.getRange(row, c["Grade"] + 1).setValue(g.grade);
  found.sheet.getRange(row, c["Status_Label"] + 1).setValue(g.label);

  return {
    ok: true,
    message: rule.label + " (" + (rule.points > 0 ? "+" : "") + rule.points + ") tersimpan.",
    entry: {
      date: today,
      timestamp: stamp,
      memberId: memberId,
      memberName: m.name,
      ruleId: rule.id,
      label: rule.label,
      points: rule.points,
      note: note
    },
    totalBefore: m.totalPoints,
    totalAfter: newTotal,
    member: {
      id: memberId,
      name: m.name,
      className: m.className,
      nis: m.nis,
      totalAttendance: newAttendance,
      attendancePoints: newAttPts,
      bonusPoints: newBonus,
      totalPoints: newTotal,
      grade: g.grade,
      statusLabel: g.label
    }
  };
}
