import { initializeApp } from 'firebase/app';
import {
  createUserWithEmailAndPassword,
  getAuth,
  GoogleAuthProvider,
  signInWithEmailAndPassword,
  signInWithPopup,
  signOut,
  updateProfile,
} from 'firebase/auth';
import { getFirestore } from 'firebase/firestore';
import firebaseConfig from '../firebase-applet-config.json';

export const APP_VERSION = '1.18.10';
export const ADMIN_APP_VERSION = '1.19.0-erp6';
export const ERP_APP_VERSION = '1.19.0-erp6';
export const SUPER_ADMIN_EMAIL = 'hashanbuddika1219@gmail.com';

const app = initializeApp(firebaseConfig);
export const db = getFirestore(app, firebaseConfig.firestoreDatabaseId);
export const auth = getAuth(app);

export enum OperationType {
  CREATE = 'create',
  UPDATE = 'update',
  DELETE = 'delete',
  LIST = 'list',
  GET = 'get',
  WRITE = 'write',
}

export interface FirestoreErrorInfo {
  error: string;
  operationType: OperationType;
  path: string | null;
  authInfo: {
    userId?: string | null;
    email?: string | null;
    emailVerified?: boolean | null;
    isAnonymous?: boolean | null;
    tenantId?: string | null;
    providerInfo?: { providerId?: string | null; email?: string | null }[];
  };
}

export function handleFirestoreError(
  error: unknown,
  operationType: OperationType,
  path: string | null
): never {
  const u = auth.currentUser;
  const errInfo: FirestoreErrorInfo = {
    error: error instanceof Error ? error.message : String(error),
    operationType,
    path,
    authInfo: {
      userId: u?.uid,
      email: u?.email,
      emailVerified: u?.emailVerified,
      isAnonymous: u?.isAnonymous,
      tenantId: u?.tenantId,
      providerInfo:
        u?.providerData?.map((p) => ({ providerId: p.providerId, email: p.email })) || [],
    },
  };
  console.error('Firestore Error: ', JSON.stringify(errInfo));
  throw new Error(JSON.stringify(errInfo));
}

export function isSuperAdminEmail(email: string | null | undefined): boolean {
  return (email ?? '').trim().toLowerCase() === SUPER_ADMIN_EMAIL;
}

export async function signInWithGooglePopup(): Promise<{ ok: boolean; errorCode?: string; message?: string }> {
  const standaloneUrl = new URL(window.location.href);
  if (standaloneUrl.hostname === '127.0.0.1') {
    standaloneUrl.hostname = 'localhost';
    window.location.replace(standaloneUrl.toString());
    return { ok: false };
  }
  try {
    const provider = new GoogleAuthProvider();
    provider.setCustomParameters({ prompt: 'select_account' });
    await signInWithPopup(auth, provider);
    return { ok: true };
  } catch (err: unknown) {
    const code = (err as { code?: string })?.code || 'unknown';
    const message = (err as { message?: string })?.message || 'Sign-in failed';
    return { ok: false, errorCode: code, message };
  }
}

export async function signInWithEmail(
  email: string,
  password: string
): Promise<{ ok: boolean; message?: string }> {
  try {
    await signInWithEmailAndPassword(auth, email.trim(), password);
    return { ok: true };
  } catch (err: unknown) {
    const code = (err as { code?: string })?.code || '';
    if (code === 'auth/invalid-credential' || code === 'auth/wrong-password' || code === 'auth/user-not-found') {
      return { ok: false, message: 'Invalid email or password. Tap Create Account or Continue with Google.' };
    }
    return { ok: false, message: (err as { message?: string })?.message || 'Sign-in failed' };
  }
}

export async function createAccountWithEmail(
  email: string,
  password: string,
  displayName: string
): Promise<{ ok: boolean; message?: string }> {
  const cleanName = displayName.trim().slice(0, 80);
  try {
    if (cleanName) {
      try {
        localStorage.setItem('billqiva_pending_signup_name', cleanName);
      } catch {
        // ignore storage restrictions
      }
    }
    const cred = await createUserWithEmailAndPassword(auth, email.trim(), password);
    if (cleanName) {
      await updateProfile(cred.user, { displayName: cleanName }).catch(() => {});
    }
    return { ok: true };
  } catch (err: unknown) {
    try {
      localStorage.removeItem('billqiva_pending_signup_name');
    } catch {
      // ignore
    }
    const code = (err as { code?: string })?.code || '';
    if (code === 'auth/email-already-in-use') {
      return { ok: false, message: 'This email is already registered. Tap Sign In instead.' };
    }
    if (code === 'auth/weak-password') {
      return { ok: false, message: 'Password must be at least 6 characters.' };
    }
    return { ok: false, message: (err as { message?: string })?.message || 'Account creation failed' };
  }
}

export async function signOutUser(): Promise<void> {
  await signOut(auth);
}
