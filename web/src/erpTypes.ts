export type ErpModuleKey =
  | 'dashboard'
  | 'job_orders'
  | 'inventory'
  | 'warehouses'
  | 'materials'
  | 'material_requests'
  | 'material_receiving'
  | 'material_issuing'
  | 'material_returns'
  | 'production'
  | 'products'
  | 'quality_control'
  | 'wastage'
  | 'suppliers'
  | 'purchases'
  | 'employees'
  | 'costing'
  | 'reports'
  | 'settings';

export interface ErpModuleCatalogEntry {
  key: ErpModuleKey;
  defaultName: string;
  category: 'Core' | 'Inventory' | 'Operations' | 'Production' | 'Commercial' | 'Administration';
  description: string;
  defaultIcon: string;
  milestone: number;
  protectedCore?: boolean;
}

export const ERP_MODULE_CATALOG: ErpModuleCatalogEntry[] = [
  { key: 'dashboard', defaultName: 'Dashboard', category: 'Core', description: 'Configurable company KPIs, alerts, and live operational summaries.', defaultIcon: 'layout-dashboard', milestone: 1 },
  { key: 'job_orders', defaultName: 'Job & Order Management', category: 'Operations', description: 'Customer and internal job orders, priorities, material plans, and progress.', defaultIcon: 'clipboard-list', milestone: 4 },
  { key: 'inventory', defaultName: 'Inventory Management', category: 'Inventory', description: 'Multi-type items, atomic stock balances, batch/serial/expiry, and Barcode/QR.', defaultIcon: 'boxes', milestone: 3 },
  { key: 'warehouses', defaultName: 'Warehouse Management', category: 'Inventory', description: 'Multiple warehouses, storage locations, transfers, and stock verification.', defaultIcon: 'warehouse', milestone: 3 },
  { key: 'materials', defaultName: 'Material Management', category: 'Inventory', description: 'Raw materials, packaging, consumables, specifications, and reorder rules.', defaultIcon: 'layers', milestone: 3 },
  { key: 'material_requests', defaultName: 'Material Requests', category: 'Operations', description: 'Multi-level request → approval → allocation → receiving → issue workflow.', defaultIcon: 'file-input', milestone: 4 },
  { key: 'material_receiving', defaultName: 'Material Receiving', category: 'Operations', description: 'Goods receiving notes (GRN) and incoming material verification.', defaultIcon: 'package-check', milestone: 4 },
  { key: 'material_issuing', defaultName: 'Material Issuing', category: 'Operations', description: 'Job-wise and department-wise material issuing with full ledger tracking.', defaultIcon: 'package-minus', milestone: 4 },
  { key: 'material_returns', defaultName: 'Material Returns', category: 'Operations', description: 'Unused, damaged, and extra material return recording back to stores.', defaultIcon: 'undo-2', milestone: 4 },
  { key: 'production', defaultName: 'Production Management', category: 'Production', description: 'Configurable stages, production batches, schedules, and efficiency.', defaultIcon: 'factory', milestone: 5 },
  { key: 'products', defaultName: 'Product Management', category: 'Production', description: 'Finished and semi-finished products, specs, and finished-goods receiving.', defaultIcon: 'package', milestone: 3 },
  { key: 'quality_control', defaultName: 'Quality Control', category: 'Production', description: 'Incoming, in-process, and finished inspection standards and approvals.', defaultIcon: 'shield-check', milestone: 5 },
  { key: 'wastage', defaultName: 'Wastage & Consumption Variance', category: 'Production', description: 'Expected vs actual material usage, wastage tracking, and variance alerts.', defaultIcon: 'gauge', milestone: 5 },
  { key: 'suppliers', defaultName: 'Supplier Management', category: 'Commercial', description: 'Supplier registry, contacts, lead times, and supply history.', defaultIcon: 'truck', milestone: 6 },
  { key: 'purchases', defaultName: 'Purchase Management', category: 'Commercial', description: 'Purchase requests, purchase orders, receiving, and purchase returns.', defaultIcon: 'shopping-bag', milestone: 6 },
  { key: 'employees', defaultName: 'Employee & Role Permissions', category: 'Administration', description: 'Company employees, default & custom roles, and granular action permissions.', defaultIcon: 'users', milestone: 2 },
  { key: 'costing', defaultName: 'Cost Management', category: 'Commercial', description: 'Raw material, labour, packaging, machine, utility, and per-unit costing.', defaultIcon: 'calculator', milestone: 6 },
  { key: 'reports', defaultName: 'Reports & Analytics', category: 'Core', description: 'Daily/weekly/monthly/yearly ERP reports with PDF, Excel, and CSV export.', defaultIcon: 'bar-chart-3', milestone: 7 },
  { key: 'settings', defaultName: 'Company Setup & Custom Fields', category: 'Administration', description: 'Company profile, departments, units, workflows, and Custom Field Builder.', defaultIcon: 'settings', milestone: 2, protectedCore: true },
];

export const ERP_DEFAULT_ROLES: { id: string; label: string }[] = [
  { id: 'company_owner', label: 'Company Owner' },
  { id: 'company_admin', label: 'Company Administrator' },
  { id: 'factory_manager', label: 'Factory Manager' },
  { id: 'production_manager', label: 'Production Manager' },
  { id: 'material_supervisor', label: 'Material Supervisor' },
  { id: 'warehouse_supervisor', label: 'Warehouse Supervisor' },
  { id: 'storekeeper', label: 'Storekeeper' },
  { id: 'quality_controller', label: 'Quality Controller' },
  { id: 'employee', label: 'Employee' },
];

export const ERP_ICON_OPTIONS: { id: string; label: string }[] = [
  { id: 'layout-dashboard', label: 'Dashboard' },
  { id: 'boxes', label: 'Inventory' },
  { id: 'warehouse', label: 'Warehouse' },
  { id: 'layers', label: 'Materials' },
  { id: 'clipboard-list', label: 'Job Orders' },
  { id: 'file-input', label: 'Requests' },
  { id: 'package-check', label: 'Receiving' },
  { id: 'package-minus', label: 'Issuing' },
  { id: 'undo-2', label: 'Returns' },
  { id: 'factory', label: 'Production' },
  { id: 'package', label: 'Products' },
  { id: 'shield-check', label: 'Quality' },
  { id: 'gauge', label: 'Wastage' },
  { id: 'truck', label: 'Suppliers' },
  { id: 'shopping-bag', label: 'Purchasing' },
  { id: 'calculator', label: 'Costing' },
  { id: 'users', label: 'Employees' },
  { id: 'bar-chart-3', label: 'Reports' },
  { id: 'settings', label: 'Settings' },
  { id: 'folder', label: 'Folder' },
];

export interface ErpSettingsDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  companyLogoUrl: string;
  registrationDetails: string;
  currency: string;
  timeZone: string;
  dateFormat: string;
  language: string;
  measurementUnits: string[];
  allowNegativeStock: boolean;
  orderTypes: string[];
  orderStatuses: string[];
  productionStages: string[];
  inventoryTypes: string[];
  dashboardWidgets: string[];
  sampleInitialized: boolean;
  updatedAt: number;
}

export interface ErpMenuDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  name: string;
  icon: string;
  description: string;
  displayOrder: number;
  parentMenuId: string;
  moduleKey: ErpModuleKey;
  allowedRoleIds: string[];
  isActive: boolean;
  isArchived: boolean;
  isSample: boolean;
  createdAt: number;
  updatedAt: number;
}

export interface ErpModuleDoc {
  id: ErpModuleKey;
  shopId: string;
  ownerUid: string;
  moduleKey: ErpModuleKey;
  displayName: string;
  isEnabled: boolean;
  configJson: string;
  updatedAt: number;
}

export interface ErpAuditLogDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  actorUid: string;
  actorName: string;
  actorRole: string;
  action: string;
  entityType: string;
  entityId: string;
  summary: string;
  createdAt: number;
}

export function getErpModuleMeta(key: string): ErpModuleCatalogEntry {
  return ERP_MODULE_CATALOG.find((m) => m.key === key) || ERP_MODULE_CATALOG[0];
}
