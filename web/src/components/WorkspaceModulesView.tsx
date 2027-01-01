import React, { useEffect, useMemo, useState } from 'react';
import {
  BadgeCheck,
  Building2,
  Calendar,
  CheckCircle2,
  Clock,
  Download,
  GraduationCap,
  Plus,
  Trash2,
  Upload,
  Users,
  Wallet,
} from 'lucide-react';
import type { RegisteredShopDoc, SalesRepDoc, ShopDoc } from '../types';
import { formatDateTime, formatMoney, makeId, toCents } from '../utils';
import { evaluateActivationCycle } from '../activationCountdown';

// =========================================================================
// Shared localStorage persistence per shop for Web Tuition & Company HR
// =========================================================================
function loadShopList<T>(key: string, fallback: T[]): T[] {
  try {
    const raw = localStorage.getItem(key);
    if (!raw) return fallback;
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : fallback;
  } catch {
    return fallback;
  }
}

function saveShopList<T>(key: string, data: T[]) {
  try {
    localStorage.setItem(key, JSON.stringify(data));
  } catch {
    // ignore storage quota errors
  }
}

function todayKey(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function currentMonthKey(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
}

function parseHmMinutes(raw: string): number | null {
  const m = raw.trim().match(/^(\d{1,2})[:.](\d{2})$/);
  if (!m) return null;
  const h = parseInt(m[1], 10);
  const min = parseInt(m[2], 10);
  if (h < 0 || h > 23 || min < 0 || min > 59) return null;
  return h * 60 + min;
}

function formatHmNow(): string {
  const d = new Date();
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

// =========================================================================
// 1. TUITION CLASS / ACADEMY WORKSPACE (Classes, Students, Attendance, Fees)
// =========================================================================
interface WebTuitionClass {
  id: string;
  name: string;
  subject: string;
  schedule: string;
  monthlyFeeCents: number;
}

interface WebTuitionStudent {
  id: string;
  studentNo: string;
  name: string;
  phone: string;
  classId: string;
}

interface WebTuitionAttendance {
  id: string;
  dateKey: string;
  classId: string;
  studentId: string;
  status: 'PRESENT' | 'LATE' | 'ABSENT';
  markedAt: number;
}

interface WebTuitionFee {
  id: string;
  monthKey: string;
  classId: string;
  studentId: string;
  amountCents: number;
  paidAt: number;
}

export const TuitionWorkspaceView: React.FC<{
  shop: ShopDoc;
  onNotify: (msg: string) => void;
}> = ({ shop, onNotify }) => {
  const prefix = `billqiva_tuition_${shop.id}_`;
  const [subTab, setSubTab] = useState<'attendance' | 'fees' | 'classes' | 'students'>('attendance');
  const [classes, setClasses] = useState<WebTuitionClass[]>(() => loadShopList(`${prefix}classes`, []));
  const [students, setStudents] = useState<WebTuitionStudent[]>(() => loadShopList(`${prefix}students`, []));
  const [attendance, setAttendance] = useState<WebTuitionAttendance[]>(() => loadShopList(`${prefix}att`, []));
  const [fees, setFees] = useState<WebTuitionFee[]>(() => loadShopList(`${prefix}fees`, []));

  useEffect(() => saveShopList(`${prefix}classes`, classes), [prefix, classes]);
  useEffect(() => saveShopList(`${prefix}students`, students), [prefix, students]);
  useEffect(() => saveShopList(`${prefix}att`, attendance), [prefix, attendance]);
  useEffect(() => saveShopList(`${prefix}fees`, fees), [prefix, fees]);

  const [dateKey, setDateKey] = useState(todayKey);
  const [monthKey, setMonthKey] = useState(currentMonthKey);
  const [selClassId, setSelClassId] = useState('ALL');

  // Class form
  const [clsName, setClsName] = useState('');
  const [clsSubj, setClsSubj] = useState('');
  const [clsSched, setClsSched] = useState('');
  const [clsFee, setClsFee] = useState('');

  // Student form
  const [stName, setStName] = useState('');
  const [stPhone, setStPhone] = useState('');
  const [stClassId, setStClassId] = useState('');
  const [stNo, setStNo] = useState('');

  const cur = shop.currency || 'LKR';
  const filteredStudents = useMemo(
    () => (selClassId === 'ALL' ? students : students.filter((s) => s.classId === selClassId)),
    [students, selClassId]
  );

  const monthCollected = useMemo(
    () => fees.filter((f) => f.monthKey === monthKey).reduce((s, f) => s + f.amountCents, 0),
    [fees, monthKey]
  );

  const markAtt = (st: WebTuitionStudent, status: 'PRESENT' | 'LATE' | 'ABSENT') => {
    setAttendance((prev) => {
      const rest = prev.filter((a) => !(a.dateKey === dateKey && a.studentId === st.id));
      return [{ id: makeId('tatt'), dateKey, classId: st.classId, studentId: st.id, status, markedAt: Date.now() }, ...rest];
    });
    onNotify(`${st.name} marked ${status} ✓`);
  };

  const collectFee = (st: WebTuitionStudent) => {
    const cls = classes.find((c) => c.id === st.classId);
    const amountCents = cls?.monthlyFeeCents || 0;
    if (amountCents <= 0) return onNotify('Set a monthly fee on this class first');
    const exists = fees.some((f) => f.monthKey === monthKey && f.studentId === st.id);
    if (exists) return onNotify('Already paid for this month ✓');
    setFees((prev) => [
      { id: makeId('tfee'), monthKey, classId: st.classId, studentId: st.id, amountCents, paidAt: Date.now() },
      ...prev,
    ]);
    onNotify(`Fee ${formatMoney(amountCents, cur)} collected for ${st.name} ✓`);
  };

  const importStudentsCsv = async (file: File) => {
    const text = await file.text();
    const lines = text.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
    const added: WebTuitionStudent[] = [];
    const defaultClass = classes[0]?.id || '';
    lines.forEach((line, idx) => {
      if (idx === 0 && /name/i.test(line)) return;
      const cols = line.split(',').map((c) => c.trim().replace(/^"|"$/g, ''));
      if (!cols[0]) return;
      added.push({
        id: makeId('stu'),
        studentNo: cols[2] || `ST-${String(students.length + added.length + 1).padStart(3, '0')}`,
        name: cols[0],
        phone: cols[1] || '',
        classId: defaultClass,
      });
    });
    if (added.length > 0) {
      setStudents((prev) => [...added, ...prev]);
      onNotify(`Imported ${added.length} students ✓`);
    } else {
      onNotify('No valid rows found (Format: Name, Phone, StudentNo)');
    }
  };

  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="hero-card col" style={{ gap: 6, background: 'linear-gradient(135deg,#065f46,#059669)' }}>
        <div className="row-between">
          <span className="row" style={{ fontWeight: 800, fontSize: 16 }}>
            <GraduationCap size={20} /> Tuition &amp; Academy Manager
          </span>
          <span className="badge" style={{ background: 'rgba(255,255,255,0.2)', color: '#fff' }}>
            {classes.length} Classes • {students.length} Students
          </span>
        </div>
        <div style={{ fontSize: 12.5, opacity: 0.9 }}>
          {monthKey} Fees Collected: <strong className="tnum">{formatMoney(monthCollected, cur)}</strong>
        </div>
      </div>

      <div className="chip-bar">
        {([
          ['attendance', 'Daily Attendance'],
          ['fees', 'Monthly Fees'],
          ['classes', `Classes (${classes.length})`],
          ['students', `Students (${students.length})`],
        ] as const).map(([k, lbl]) => (
          <button key={k} className={`chip ${subTab === k ? 'active' : ''}`} onClick={() => setSubTab(k)}>
            {lbl}
          </button>
        ))}
      </div>

      {subTab === 'classes' && (
        <div className="col" style={{ gap: 10 }}>
          <div className="card col" style={{ gap: 8 }}>
            <div style={{ fontWeight: 800 }}>Add Class / Course</div>
            <div className="grid-2">
              <input className="input" placeholder="Class Name (e.g. Grade 11 Maths) *" value={clsName} onChange={(e) => setClsName(e.target.value)} />
              <input className="input" placeholder="Subject / Batch" value={clsSubj} onChange={(e) => setClsSubj(e.target.value)} />
            </div>
            <div className="grid-2">
              <input className="input" placeholder="Schedule (e.g. Sat 8:30 AM)" value={clsSched} onChange={(e) => setClsSched(e.target.value)} />
              <input className="input tnum" type="number" placeholder={`Monthly Fee (${cur})`} value={clsFee} onChange={(e) => setClsFee(e.target.value)} />
            </div>
            <button
              className="btn btn-primary"
              onClick={() => {
                if (!clsName.trim()) return onNotify('Enter class name');
                setClasses((prev) => [
                  { id: makeId('cls'), name: clsName.trim(), subject: clsSubj.trim(), schedule: clsSched.trim(), monthlyFeeCents: toCents(clsFee) },
                  ...prev,
                ]);
                setClsName(''); setClsSubj(''); setClsSched(''); setClsFee('');
                onNotify('Class added ✓');
              }}
            >
              <Plus size={15} /> Add Class
            </button>
          </div>
          {classes.map((c) => (
            <div key={c.id} className="card row-between">
              <div>
                <div style={{ fontWeight: 800 }}>{c.name}</div>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                  {c.subject || 'General'} {c.schedule ? `• ${c.schedule}` : ''} • Fee: <strong>{formatMoney(c.monthlyFeeCents, cur)}</strong>
                </div>
              </div>
              <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => setClasses((prev) => prev.filter((x) => x.id !== c.id))}>
                <Trash2 size={14} />
              </button>
            </div>
          ))}
        </div>
      )}

      {subTab === 'students' && (
        <div className="col" style={{ gap: 10 }}>
          <div className="card col" style={{ gap: 8 }}>
            <div className="row-between">
              <div style={{ fontWeight: 800 }}>Add Student</div>
              <label className="btn btn-outline btn-sm" style={{ cursor: 'pointer' }}>
                <Upload size={13} /> Import CSV
                <input
                  type="file"
                  accept=".csv,.txt"
                  style={{ display: 'none' }}
                  onChange={(e) => {
                    const f = e.target.files?.[0];
                    if (f) importStudentsCsv(f);
                    e.target.value = '';
                  }}
                />
              </label>
            </div>
            <div className="grid-2">
              <input className="input" placeholder="Student Name *" value={stName} onChange={(e) => setStName(e.target.value)} />
              <input className="input" placeholder="Parent / Phone" value={stPhone} onChange={(e) => setStPhone(e.target.value)} />
            </div>
            <div className="grid-2">
              <input className="input" placeholder="Student ID (auto if blank)" value={stNo} onChange={(e) => setStNo(e.target.value)} />
              <select className="input" value={stClassId} onChange={(e) => setStClassId(e.target.value)}>
                <option value="">Select Class...</option>
                {classes.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
            </div>
            <button
              className="btn btn-primary"
              onClick={() => {
                if (!stName.trim()) return onNotify('Enter student name');
                setStudents((prev) => [
                  {
                    id: makeId('stu'),
                    studentNo: stNo.trim() || `ST-${String(prev.length + 1).padStart(3, '0')}`,
                    name: stName.trim(),
                    phone: stPhone.trim(),
                    classId: stClassId || classes[0]?.id || '',
                  },
                  ...prev,
                ]);
                setStName(''); setStPhone(''); setStNo('');
                onNotify('Student added ✓');
              }}
            >
              <Plus size={15} /> Add Student
            </button>
          </div>
          {students.map((st) => {
            const cls = classes.find((c) => c.id === st.classId);
            return (
              <div key={st.id} className="card row-between">
                <div>
                  <div style={{ fontWeight: 800 }}>{st.name} <span className="badge badge-blue">{st.studentNo}</span></div>
                  <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{cls?.name || 'Unassigned'} {st.phone ? `• ${st.phone}` : ''}</div>
                </div>
                <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => setStudents((prev) => prev.filter((x) => x.id !== st.id))}>
                  <Trash2 size={14} />
                </button>
              </div>
            );
          })}
        </div>
      )}

      {subTab === 'attendance' && (
        <div className="col" style={{ gap: 10 }}>
          <div className="card grid-2">
            <div>
              <label className="label">Date</label>
              <input className="input" type="date" value={dateKey} onChange={(e) => setDateKey(e.target.value)} />
            </div>
            <div>
              <label className="label">Class Filter</label>
              <select className="input" value={selClassId} onChange={(e) => setSelClassId(e.target.value)}>
                <option value="ALL">All Classes</option>
                {classes.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
            </div>
          </div>
          {filteredStudents.length === 0 ? (
            <div className="card" style={{ textAlign: 'center', color: 'var(--text-subtle)' }}>Add students first to mark daily attendance.</div>
          ) : (
            filteredStudents.map((st) => {
              const rec = attendance.find((a) => a.dateKey === dateKey && a.studentId === st.id);
              return (
                <div key={st.id} className="card row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                  <div>
                    <div style={{ fontWeight: 800 }}>{st.name} <span style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>({st.studentNo})</span></div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{classes.find((c) => c.id === st.classId)?.name || 'Class'}</div>
                  </div>
                  <div className="row" style={{ gap: 5 }}>
                    {(['PRESENT', 'LATE', 'ABSENT'] as const).map((status) => (
                      <button
                        key={status}
                        className={`chip ${rec?.status === status ? 'active' : ''}`}
                        onClick={() => markAtt(st, status)}
                      >
                        {status}
                      </button>
                    ))}
                  </div>
                </div>
              );
            })
          )}
        </div>
      )}

      {subTab === 'fees' && (
        <div className="col" style={{ gap: 10 }}>
          <div className="card grid-2">
            <div>
              <label className="label">Billing Month</label>
              <input className="input" type="month" value={monthKey} onChange={(e) => setMonthKey(e.target.value)} />
            </div>
            <div>
              <label className="label">Class Filter</label>
              <select className="input" value={selClassId} onChange={(e) => setSelClassId(e.target.value)}>
                <option value="ALL">All Classes</option>
                {classes.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
            </div>
          </div>
          {filteredStudents.map((st) => {
            const cls = classes.find((c) => c.id === st.classId);
            const paid = fees.find((f) => f.monthKey === monthKey && f.studentId === st.id);
            return (
              <div key={st.id} className="card row-between">
                <div>
                  <div style={{ fontWeight: 800 }}>{st.name}</div>
                  <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                    {cls?.name || 'Class'} • {formatMoney(cls?.monthlyFeeCents || 0, cur)}
                  </div>
                </div>
                {paid ? (
                  <span className="badge badge-emerald"><CheckCircle2 size={13} /> Paid</span>
                ) : (
                  <button className="btn btn-emerald btn-sm" onClick={() => collectFee(st)}>
                    <Wallet size={14} /> Collect Fee
                  </button>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
};

// =========================================================================
// 2. COMPANY ATTENDANCE / HR WORKSPACE (Auto-Calculated 3-Shift Engine)
// =========================================================================
interface WebCompanyEmp {
  id: string;
  empNo: string;
  name: string;
  department: string;
  designation: string;
  shift: 'MORNING' | 'AFTERNOON' | 'NIGHT';
}

interface WebCompanyAtt {
  id: string;
  dateKey: string;
  empId: string;
  shift: string;
  inTime: string;
  outTime: string;
  status: 'PRESENT' | 'LATE' | 'HALF_DAY' | 'ABSENT' | 'LEAVE';
  lateMinutes: number;
  workedMinutes: number;
  otMinutes: number;
}

const SHIFT_WINDOWS: Record<'MORNING' | 'AFTERNOON' | 'NIGHT', { label: string; startMin: number; durationMin: number }> = {
  MORNING: { label: 'Shift 1 (06:00–14:00)', startMin: 6 * 60, durationMin: 8 * 60 },
  AFTERNOON: { label: 'Shift 2 (14:00–22:00)', startMin: 14 * 60, durationMin: 8 * 60 },
  NIGHT: { label: 'Shift 3 (22:00–06:00)', startMin: 22 * 60, durationMin: 8 * 60 },
};

export const CompanyAttendanceWorkspaceView: React.FC<{
  shop: ShopDoc;
  onNotify: (msg: string) => void;
}> = ({ shop, onNotify }) => {
  const prefix = `billqiva_hr_${shop.id}_`;
  const [subTab, setSubTab] = useState<'daily' | 'monthly' | 'employees'>('daily');
  const [employees, setEmployees] = useState<WebCompanyEmp[]>(() => loadShopList(`${prefix}emps`, []));
  const [records, setRecords] = useState<WebCompanyAtt[]>(() => loadShopList(`${prefix}att`, []));
  const [graceMin, setGraceMin] = useState(15);
  const [halfDayLateMin, setHalfDayLateMin] = useState(120);
  const [dateKey, setDateKey] = useState(todayKey);
  const [monthKey, setMonthKey] = useState(currentMonthKey);

  // Add employee fields
  const [empName, setEmpName] = useState('');
  const [empNo, setEmpNo] = useState('');
  const [empDept, setEmpDept] = useState('Operations');
  const [empDesig, setEmpDesig] = useState('Staff');
  const [empShift, setEmpShift] = useState<'MORNING' | 'AFTERNOON' | 'NIGHT'>('MORNING');

  useEffect(() => saveShopList(`${prefix}emps`, employees), [prefix, employees]);
  useEffect(() => saveShopList(`${prefix}att`, records), [prefix, records]);

  const autoPunchIn = (emp: WebCompanyEmp) => {
    const nowHm = formatHmNow();
    const nowMin = parseHmMinutes(nowHm) ?? 480;
    // Detect nearest shift automatically if close, or use assigned shift
    const shiftDef = SHIFT_WINDOWS[emp.shift] || SHIFT_WINDOWS.MORNING;
    let delta = nowMin - shiftDef.startMin;
    if (delta < -720) delta += 1440;
    if (delta > 720) delta -= 1440;
    const lateMinutes = Math.max(0, delta);
    const status: WebCompanyAtt['status'] =
      lateMinutes >= halfDayLateMin ? 'HALF_DAY' : lateMinutes > graceMin ? 'LATE' : 'PRESENT';
    setRecords((prev) => {
      const rest = prev.filter((r) => !(r.dateKey === dateKey && r.empId === emp.id));
      return [
        {
          id: makeId('hatt'),
          dateKey,
          empId: emp.id,
          shift: shiftDef.label,
          inTime: nowHm,
          outTime: '',
          status,
          lateMinutes,
          workedMinutes: 0,
          otMinutes: 0,
        },
        ...rest,
      ];
    });
    onNotify(`${emp.name}: Auto-punched ${status} (${nowHm}${lateMinutes > 0 ? ` • ${lateMinutes}m late` : ''}) ✓`);
  };

  const autoPunchOut = (emp: WebCompanyEmp, rec: WebCompanyAtt) => {
    const outHm = formatHmNow();
    const inM = parseHmMinutes(rec.inTime) ?? 480;
    const outM = parseHmMinutes(outHm) ?? 960;
    const worked = outM >= inM ? outM - inM : outM + 1440 - inM;
    const shiftDef = SHIFT_WINDOWS[emp.shift] || SHIFT_WINDOWS.MORNING;
    const ot = Math.max(0, worked - shiftDef.durationMin);
    setRecords((prev) =>
      prev.map((r) => (r.id === rec.id ? { ...r, outTime: outHm, workedMinutes: worked, otMinutes: ot } : r))
    );
    onNotify(`${emp.name}: Out ${outHm} • Worked ${(worked / 60).toFixed(1)}h${ot > 0 ? ` • OT ${ot}m` : ''} ✓`);
  };

  const exportMonthlyCsv = () => {
    const monthRecs = records.filter((r) => r.dateKey.startsWith(monthKey));
    const rows = ['Date,EmpNo,Name,Department,Shift,In,Out,Status,LateMin,WorkedMin,OTMin'];
    monthRecs.forEach((r) => {
      const e = employees.find((x) => x.id === r.empId);
      rows.push(
        `"${r.dateKey}","${e?.empNo || ''}","${e?.name || ''}","${e?.department || ''}","${r.shift}","${r.inTime}","${r.outTime}","${r.status}",${r.lateMinutes},${r.workedMinutes},${r.otMinutes}`
      );
    });
    const blob = new Blob([rows.join('\n')], { type: 'text/csv;charset=utf-8' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `BILLQIVA-Attendance-${monthKey}.csv`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 1000);
    onNotify(`Exported Attendance ${monthKey} CSV ✓`);
  };

  const todayRecs = records.filter((r) => r.dateKey === dateKey);
  const presentCount = todayRecs.filter((r) => r.status === 'PRESENT').length;
  const lateCount = todayRecs.filter((r) => r.status === 'LATE').length;

  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="hero-card col" style={{ gap: 6, background: 'linear-gradient(135deg,#0c4a6e,#0284c7)' }}>
        <div className="row-between">
          <span className="row" style={{ fontWeight: 800, fontSize: 16 }}>
            <Building2 size={20} /> Company Attendance &amp; HR
          </span>
          <span className="badge" style={{ background: 'rgba(255,255,255,0.2)', color: '#fff' }}>
            {employees.length} Employees
          </span>
        </div>
        <div style={{ fontSize: 12.5, opacity: 0.92 }}>
          Today ({dateKey}): <strong>{presentCount} Present</strong> • <strong>{lateCount} Late</strong> • Auto-Calculated Shift Rules
        </div>
      </div>

      <div className="chip-bar">
        <button className={`chip ${subTab === 'daily' ? 'active' : ''}`} onClick={() => setSubTab('daily')}>Daily Roll-Call</button>
        <button className={`chip ${subTab === 'monthly' ? 'active' : ''}`} onClick={() => setSubTab('monthly')}>Monthly Sheet</button>
        <button className={`chip ${subTab === 'employees' ? 'active' : ''}`} onClick={() => setSubTab('employees')}>Employees ({employees.length})</button>
      </div>

      {subTab === 'employees' && (
        <div className="col" style={{ gap: 10 }}>
          <div className="card col" style={{ gap: 8 }}>
            <div style={{ fontWeight: 800 }}>Add Employee</div>
            <div className="grid-2">
              <input className="input" placeholder="Employee Name *" value={empName} onChange={(e) => setEmpName(e.target.value)} />
              <input className="input" placeholder="Emp No (auto if blank)" value={empNo} onChange={(e) => setEmpNo(e.target.value)} />
            </div>
            <div className="grid-2">
              <input className="input" placeholder="Department" value={empDept} onChange={(e) => setEmpDept(e.target.value)} />
              <input className="input" placeholder="Designation" value={empDesig} onChange={(e) => setEmpDesig(e.target.value)} />
            </div>
            <select className="input" value={empShift} onChange={(e) => setEmpShift(e.target.value as 'MORNING' | 'AFTERNOON' | 'NIGHT')}>
              <option value="MORNING">Shift 1 — Morning (06:00–14:00)</option>
              <option value="AFTERNOON">Shift 2 — Afternoon (14:00–22:00)</option>
              <option value="NIGHT">Shift 3 — Night (22:00–06:00)</option>
            </select>
            <button
              className="btn btn-primary"
              onClick={() => {
                if (!empName.trim()) return onNotify('Enter employee name');
                setEmployees((prev) => [
                  {
                    id: makeId('emp'),
                    empNo: empNo.trim() || `EMP-${String(prev.length + 1).padStart(3, '0')}`,
                    name: empName.trim(),
                    department: empDept.trim() || 'Operations',
                    designation: empDesig.trim() || 'Staff',
                    shift: empShift,
                  },
                  ...prev,
                ]);
                setEmpName(''); setEmpNo('');
                onNotify('Employee added ✓');
              }}
            >
              <Plus size={15} /> Add Employee
            </button>
          </div>
          {employees.map((e) => (
            <div key={e.id} className="card row-between">
              <div>
                <div style={{ fontWeight: 800 }}>{e.name} <span className="badge badge-blue">{e.empNo}</span></div>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{e.department} • {e.designation} • {SHIFT_WINDOWS[e.shift].label}</div>
              </div>
              <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => setEmployees((prev) => prev.filter((x) => x.id !== e.id))}>
                <Trash2 size={14} />
              </button>
            </div>
          ))}
        </div>
      )}

      {subTab === 'daily' && (
        <div className="col" style={{ gap: 10 }}>
          <div className="card grid-2">
            <div>
              <label className="label">Attendance Date</label>
              <input className="input" type="date" value={dateKey} onChange={(e) => setDateKey(e.target.value)} />
            </div>
            <div>
              <label className="label">Late Grace (min) / Half-Day (min)</label>
              <div className="row" style={{ gap: 6 }}>
                <input className="input tnum" type="number" value={graceMin} onChange={(e) => setGraceMin(Math.max(0, Number(e.target.value) || 0))} />
                <input className="input tnum" type="number" value={halfDayLateMin} onChange={(e) => setHalfDayLateMin(Math.max(30, Number(e.target.value) || 120))} />
              </div>
            </div>
          </div>
          {employees.length === 0 ? (
            <div className="card" style={{ textAlign: 'center', color: 'var(--text-subtle)' }}>Add employees first to run 1-tap auto-calculated attendance.</div>
          ) : (
            employees.map((e) => {
              const rec = todayRecs.find((r) => r.empId === e.id);
              return (
                <div key={e.id} className="card row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                  <div>
                    <div style={{ fontWeight: 800 }}>{e.name} <span style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>({e.empNo})</span></div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                      {e.department} • {rec ? `${rec.status} • In ${rec.inTime}${rec.outTime ? ` • Out ${rec.outTime}` : ''}${rec.lateMinutes > 0 ? ` • Late ${rec.lateMinutes}m` : ''}` : SHIFT_WINDOWS[e.shift].label}
                    </div>
                  </div>
                  <div className="row" style={{ gap: 6 }}>
                    {!rec ? (
                      <button className="btn btn-emerald btn-sm" onClick={() => autoPunchIn(e)}>
                        <Clock size={14} /> Auto Punch In
                      </button>
                    ) : !rec.outTime ? (
                      <button className="btn btn-primary btn-sm" onClick={() => autoPunchOut(e, rec)}>
                        <Clock size={14} /> Punch Out
                      </button>
                    ) : (
                      <span className="badge badge-emerald">Done ({(rec.workedMinutes / 60).toFixed(1)}h)</span>
                    )}
                  </div>
                </div>
              );
            })
          )}
        </div>
      )}

      {subTab === 'monthly' && (
        <div className="col" style={{ gap: 10 }}>
          <div className="card row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
            <input className="input" style={{ maxWidth: 180 }} type="month" value={monthKey} onChange={(e) => setMonthKey(e.target.value)} />
            <button className="btn btn-primary btn-sm" onClick={exportMonthlyCsv}>
              <Download size={14} /> Export Monthly CSV / Excel
            </button>
          </div>
          {employees.map((e) => {
            const empMonth = records.filter((r) => r.dateKey.startsWith(monthKey) && r.empId === e.id);
            const p = empMonth.filter((r) => r.status === 'PRESENT').length;
            const l = empMonth.filter((r) => r.status === 'LATE').length;
            const otH = (empMonth.reduce((s, r) => s + r.otMinutes, 0) / 60).toFixed(1);
            return (
              <div key={e.id} className="card row-between">
                <div>
                  <div style={{ fontWeight: 800 }}>{e.name}</div>
                  <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{e.department} • {e.empNo}</div>
                </div>
                <div className="row" style={{ gap: 6 }}>
                  <span className="badge badge-emerald">P: {p}</span>
                  <span className="badge badge-amber">L: {l}</span>
                  <span className="badge badge-blue">OT: {otH}h</span>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
};

// =========================================================================
// 3. SALES REP 4-DIGIT REFERRAL PARTNER PORTAL (Live Firestore Synced)
// =========================================================================
export const SalesRepPortalView: React.FC<{
  repProfile: SalesRepDoc;
  referredShops: RegisteredShopDoc[];
}> = ({ repProfile, referredShops }) => {
  const now = Date.now();
  const activeCount = referredShops.filter((s) => s.status === 'ACTIVE' && (!s.expiresAt || s.expiresAt > now)).length;
  const estCommission = activeCount * (repProfile.commissionPerShopCents || 0);

  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="hero-card col" style={{ gap: 8, background: 'linear-gradient(135deg,#064e3b,#047857,#0f766e)' }}>
        <div className="row-between">
          <div className="row" style={{ gap: 8 }}>
            <BadgeCheck size={24} color="#a7f3d0" />
            <div>
              <div style={{ fontWeight: 800, fontSize: 18 }}>{repProfile.name}</div>
              <div style={{ fontSize: 12, opacity: 0.85 }}>BILLQIVA Sales Rep • Code #{repProfile.repCode}</div>
            </div>
          </div>
          <span className="badge" style={{ background: 'rgba(255,255,255,0.2)', color: '#fff', fontSize: 14 }}>
            #{repProfile.repCode}
          </span>
        </div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3,1fr)', gap: 8 }}>
          <div><div style={{ fontSize: 11, opacity: 0.75 }}>Total Shops</div><div style={{ fontSize: 20, fontWeight: 800 }}>{referredShops.length}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.75 }}>Active</div><div style={{ fontSize: 20, fontWeight: 800, color: '#a7f3d0' }}>{activeCount}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.75 }}>Est. Comm.</div><div style={{ fontSize: 16, fontWeight: 800 }}>{formatMoney(estCommission)}</div></div>
        </div>
      </div>

      {referredShops.length === 0 ? (
        <div className="card" style={{ textAlign: 'center', color: 'var(--text-subtle)', padding: 28 }}>
          <Users size={28} style={{ opacity: 0.4, marginBottom: 8 }} />
          <div>No shops registered under code <strong>#{repProfile.repCode}</strong> yet.</div>
        </div>
      ) : (
        referredShops.map((sh) => {
          const cycle = evaluateActivationCycle({
            status: sh.status,
            plan: sh.plan,
            expiresAt: sh.expiresAt,
            createdAt: sh.createdAt,
            isSuperAdmin: false,
            nowMs: now,
          });
          return (
            <div key={sh.uid} className="card col" style={{ gap: 6 }}>
              <div className="row-between">
                <div>
                  <div style={{ fontWeight: 800 }}>{sh.shopName || sh.displayName || 'Unnamed Shop'}</div>
                  <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{sh.businessType || 'Retail'} • {sh.email}</div>
                </div>
                <span className={`badge ${sh.status === 'ACTIVE' ? 'badge-emerald' : 'badge-amber'}`}>{sh.status}</span>
              </div>
              <div className="row-between" style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                <span><Calendar size={12} style={{ verticalAlign: 'middle' }} /> {cycle ? cycle.compactLabel : sh.plan}</span>
                <span>Last seen: {formatDateTime(sh.lastSeenAt)}</span>
              </div>
            </div>
          );
        })
      )}
    </div>
  );
};
