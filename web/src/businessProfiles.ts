export type BusinessWorkspaceMode = 'RETAIL' | 'TUITION' | 'COMPANY_ATTENDANCE' | 'MANUFACTURING_ERP';

export interface BusinessProfileOption {
  id: string;
  displayName: string;
  iconEmoji: string;
  mode: BusinessWorkspaceMode;
  group: string;
  primaryAction: string;
}

export const BUSINESS_PROFILES: BusinessProfileOption[] = [
  { id: 'GROCERY', displayName: 'Grocery & Retail', iconEmoji: '🛒', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'SUPERMARKET', displayName: 'Supermarket / Mini Mart', iconEmoji: '🏬', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'PHARMACY', displayName: 'Pharmacy & Medical', iconEmoji: '💊', mode: 'RETAIL', group: 'Health & Medical', primaryAction: 'Dispense & Bill' },
  { id: 'HARDWARE', displayName: 'Hardware & Building', iconEmoji: '🛠️', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'CLOTHING', displayName: 'Clothing & Fashion', iconEmoji: '👕', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'ELECTRONICS', displayName: 'Electronics & Mobile', iconEmoji: '📱', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'RESTAURANT', displayName: 'Restaurant & Cafe', iconEmoji: '🍽️', mode: 'RETAIL', group: 'Food & Hospitality', primaryAction: 'Take Order' },
  { id: 'BAKERY', displayName: 'Bakery & Pastry', iconEmoji: '🥐', mode: 'RETAIL', group: 'Food & Hospitality', primaryAction: 'Start Billing' },
  { id: 'BOOKSHOP', displayName: 'Bookshop & Stationery', iconEmoji: '📚', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'SALON', displayName: 'Salon, Barber & Spa', iconEmoji: '💇', mode: 'RETAIL', group: 'Services', primaryAction: 'New Service Bill' },
  { id: 'AUTO', displayName: 'Auto Parts & Garage', iconEmoji: '🔧', mode: 'RETAIL', group: 'Services', primaryAction: 'New Job Bill' },
  { id: 'JEWELRY', displayName: 'Jewelry & Gems', iconEmoji: '💍', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'WHOLESALE', displayName: 'Wholesale & Distribution', iconEmoji: '📦', mode: 'RETAIL', group: 'Wholesale & B2B', primaryAction: 'Wholesale Bill' },
  { id: 'AGRO', displayName: 'Agriculture & Agro Shop', iconEmoji: '🌾', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'CLINIC', displayName: 'Medical Clinic & Lab', iconEmoji: '🏥', mode: 'RETAIL', group: 'Health & Medical', primaryAction: 'Patient Bill' },
  { id: 'OPTICAL', displayName: 'Optical & Eyewear', iconEmoji: '👓', mode: 'RETAIL', group: 'Health & Medical', primaryAction: 'Start Billing' },
  { id: 'FURNITURE', displayName: 'Furniture & Homeware', iconEmoji: '🛋️', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'PRINTING', displayName: 'Communication & Printing', iconEmoji: '🖨️', mode: 'RETAIL', group: 'Services', primaryAction: 'Start Billing' },
  { id: 'LAUNDRY', displayName: 'Laundry & Dry Cleaning', iconEmoji: '🧺', mode: 'RETAIL', group: 'Services', primaryAction: 'New Order' },
  { id: 'HOTEL', displayName: 'Hotel & Guest House', iconEmoji: '🏨', mode: 'RETAIL', group: 'Food & Hospitality', primaryAction: 'Room Bill' },
  { id: 'PET_SHOP', displayName: 'Pet Shop & Vet', iconEmoji: '🐾', mode: 'RETAIL', group: 'Retail & Shops', primaryAction: 'Start Billing' },
  { id: 'MANUFACTURING_ERP', displayName: 'Manufacturing ERP & Inventory Management System', iconEmoji: '🏭', mode: 'MANUFACTURING_ERP', group: 'Manufacturing & ERP', primaryAction: '+ Add Menu' },
  { id: 'TUITION', displayName: 'Tuition Class / Academy', iconEmoji: '🎓', mode: 'TUITION', group: 'Education & Fitness', primaryAction: 'Mark Attendance' },
  { id: 'GYM', displayName: 'Gym & Fitness Center', iconEmoji: '🏋️', mode: 'TUITION', group: 'Education & Fitness', primaryAction: 'Member Check-In' },
  { id: 'COMPANY_ATTENDANCE', displayName: 'Company Attendance / HR', iconEmoji: '🏢', mode: 'COMPANY_ATTENDANCE', group: 'Company & HR', primaryAction: 'Mark Attendance' },
  { id: 'FACTORY_ATTENDANCE', displayName: 'Factory / Shift Attendance', iconEmoji: '🏭', mode: 'COMPANY_ATTENDANCE', group: 'Company & HR', primaryAction: 'Mark Shift' },
  { id: 'CONSTRUCTION_HR', displayName: 'Construction / Site Workforce', iconEmoji: '👷', mode: 'COMPANY_ATTENDANCE', group: 'Company & HR', primaryAction: 'Site Roll-Call' },
  { id: 'OTHER', displayName: 'General Business', iconEmoji: '🏪', mode: 'RETAIL', group: 'Other', primaryAction: 'Start Billing' },
];

export function resolveBusinessProfile(businessType?: string | null): BusinessProfileOption {
  const raw = (businessType || '').trim().toLowerCase();
  if (!raw) return BUSINESS_PROFILES[0];
  const exact = BUSINESS_PROFILES.find(
    (p) => p.id.toLowerCase() === raw || p.displayName.toLowerCase() === raw
  );
  if (exact) return exact;
  if (raw.includes('manufacturing') || raw.includes('erp')) {
    return BUSINESS_PROFILES.find((p) => p.id === 'MANUFACTURING_ERP')!;
  }
  if (raw.includes('company') || raw.includes('attendance') || raw.includes('hr') || raw.includes('factory') || raw.includes('workforce') || raw.includes('staff')) {
    return BUSINESS_PROFILES.find((p) => p.id === 'COMPANY_ATTENDANCE')!;
  }
  if (raw.includes('tuition') || raw.includes('academy') || raw.includes('class') || raw.includes('school') || raw.includes('institute')) {
    return BUSINESS_PROFILES.find((p) => p.id === 'TUITION')!;
  }
  if (raw.includes('gym') || raw.includes('fitness')) {
    return BUSINESS_PROFILES.find((p) => p.id === 'GYM')!;
  }
  if (raw.includes('pharm') || raw.includes('medic')) return BUSINESS_PROFILES.find((p) => p.id === 'PHARMACY')!;
  if (raw.includes('hardw') || raw.includes('build')) return BUSINESS_PROFILES.find((p) => p.id === 'HARDWARE')!;
  if (raw.includes('cloth') || raw.includes('fashion') || raw.includes('textile')) return BUSINESS_PROFILES.find((p) => p.id === 'CLOTHING')!;
  if (raw.includes('restaur') || raw.includes('cafe') || raw.includes('food')) return BUSINESS_PROFILES.find((p) => p.id === 'RESTAURANT')!;
  if (raw.includes('baker') || raw.includes('pastry')) return BUSINESS_PROFILES.find((p) => p.id === 'BAKERY')!;
  if (raw.includes('electr') || raw.includes('mobile') || raw.includes('phone')) return BUSINESS_PROFILES.find((p) => p.id === 'ELECTRONICS')!;
  if (raw.includes('salon') || raw.includes('barber') || raw.includes('spa')) return BUSINESS_PROFILES.find((p) => p.id === 'SALON')!;
  if (raw.includes('super')) return BUSINESS_PROFILES.find((p) => p.id === 'SUPERMARKET')!;
  if (raw.includes('book') || raw.includes('station')) return BUSINESS_PROFILES.find((p) => p.id === 'BOOKSHOP')!;
  if (raw.includes('auto') || raw.includes('garage') || raw.includes('motor')) return BUSINESS_PROFILES.find((p) => p.id === 'AUTO')!;
  if (raw.includes('jewel') || raw.includes('gem')) return BUSINESS_PROFILES.find((p) => p.id === 'JEWELRY')!;
  if (raw.includes('whole') || raw.includes('dist')) return BUSINESS_PROFILES.find((p) => p.id === 'WHOLESALE')!;
  return {
    id: 'CUSTOM',
    displayName: (businessType || 'Grocery & Retail').trim(),
    iconEmoji: '🏪',
    mode: 'RETAIL',
    group: 'Custom',
    primaryAction: 'Start Billing',
  };
}
