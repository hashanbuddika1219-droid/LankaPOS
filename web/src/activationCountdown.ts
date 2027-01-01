export const DAY_MS = 86_400_000;
export const ACTIVATION_CYCLE_DAYS = 30;
export const WARNING_AFTER_DAYS = 28;

export interface ActivationCycleInfo {
  currentDay: number;
  totalDays: number;
  daysRemaining: number;
  daysElapsed: number;
  cycleStartMs: number;
  cycleEndMs: number;
  isExpired: boolean;
  isHardExpired: boolean;
  isDay28Warning: boolean;
  isLongTermPlan: boolean;
  compactLabel: string;
}

export function thirtyDaysFrom(nowMs: number = Date.now()): number {
  return nowMs + ACTIVATION_CYCLE_DAYS * DAY_MS;
}

export function evaluateActivationCycle(params: {
  status: string;
  plan: string;
  expiresAt: number | null | undefined;
  createdAt: number | undefined;
  isSuperAdmin: boolean;
  nowMs?: number;
}): ActivationCycleInfo | null {
  const nowMs = params.nowMs ?? Date.now();
  if (params.isSuperAdmin) return null;
  const planUpper = (params.plan || 'FREE').toUpperCase();
  const statusUpper = (params.status || 'ACTIVE').toUpperCase();
  const expiresAt = params.expiresAt && params.expiresAt > 0 ? params.expiresAt : null;
  const createdAt = params.createdAt && params.createdAt > 0 ? params.createdAt : 0;

  if (planUpper === 'LIFETIME' && !expiresAt) return null;

  if (expiresAt !== null) {
    const remainingMs = expiresAt - nowMs;
    const isHardExpired = remainingMs <= 0;
    const daysRemaining = isHardExpired ? 0 : Math.max(1, Math.ceil(remainingMs / DAY_MS));
    const isLongTermPlan = daysRemaining > ACTIVATION_CYCLE_DAYS;
    const cycleStartMs = expiresAt - ACTIVATION_CYCLE_DAYS * DAY_MS;
    const rawElapsed = Math.floor(Math.max(0, nowMs - cycleStartMs) / DAY_MS);
    const daysElapsed = isLongTermPlan ? 0 : Math.min(ACTIVATION_CYCLE_DAYS, Math.max(0, rawElapsed));
    const currentDay = isLongTermPlan ? 1 : Math.min(ACTIVATION_CYCLE_DAYS, Math.max(1, daysElapsed + 1));
    const isDay28Warning =
      statusUpper === 'ACTIVE' &&
      !isHardExpired &&
      daysRemaining >= 1 &&
      daysRemaining <= ACTIVATION_CYCLE_DAYS - WARNING_AFTER_DAYS;

    const compactLabel = isHardExpired
      ? 'Expired'
      : isLongTermPlan
      ? `${daysRemaining}d left`
      : daysRemaining === 1
      ? `Day ${currentDay}/${ACTIVATION_CYCLE_DAYS} • 1d left`
      : `Day ${currentDay}/${ACTIVATION_CYCLE_DAYS} • ${daysRemaining}d left`;

    return {
      currentDay,
      totalDays: ACTIVATION_CYCLE_DAYS,
      daysRemaining,
      daysElapsed,
      cycleStartMs,
      cycleEndMs: expiresAt,
      isExpired: isHardExpired,
      isHardExpired,
      isDay28Warning,
      isLongTermPlan,
      compactLabel,
    };
  }

  if (createdAt > 0 && statusUpper === 'ACTIVE') {
    const cycleEndMs = createdAt + ACTIVATION_CYCLE_DAYS * DAY_MS;
    const elapsedMs = Math.max(0, nowMs - createdAt);
    const daysElapsed = Math.floor(elapsedMs / DAY_MS);
    const remainingMs = cycleEndMs - nowMs;
    const isExpired = remainingMs <= 0;
    const daysRemaining = isExpired ? 0 : Math.max(1, Math.ceil(remainingMs / DAY_MS));
    const currentDay = Math.min(ACTIVATION_CYCLE_DAYS, Math.max(1, daysElapsed + 1));
    const isDay28Warning = daysElapsed >= WARNING_AFTER_DAYS;

    const compactLabel = isExpired
      ? `Day ${ACTIVATION_CYCLE_DAYS}/${ACTIVATION_CYCLE_DAYS} • Activate`
      : daysRemaining === 1
      ? `Day ${currentDay}/${ACTIVATION_CYCLE_DAYS} • 1d left`
      : `Day ${currentDay}/${ACTIVATION_CYCLE_DAYS} • ${daysRemaining}d left`;

    return {
      currentDay,
      totalDays: ACTIVATION_CYCLE_DAYS,
      daysRemaining,
      daysElapsed: Math.min(ACTIVATION_CYCLE_DAYS, daysElapsed),
      cycleStartMs: createdAt,
      cycleEndMs,
      isExpired,
      isHardExpired: false,
      isDay28Warning,
      isLongTermPlan: false,
      compactLabel,
    };
  }

  return null;
}
