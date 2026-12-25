export type LangCode = 'en' | 'si' | 'ta';

export interface Strings {
  navDashboard: string;
  navPos: string;
  navInventory: string;
  navBarcodes: string;
  navCustomers: string;
  navMore: string;
  startBilling: string;
  todaySales: string;
  netProfit: string;
  bills: string;
  lowStock: string;
  creditDue: string;
  signInGoogle: string;
  signOut: string;
  synced: string;
  addProduct: string;
  save: string;
  cancel: string;
  delete: string;
  print: string;
  pay: string;
  total: string;
  subtotal: string;
  discount: string;
  change: string;
  balanceDue: string;
  cash: string;
  card: string;
  bank: string;
  credit: string;
  walkIn: string;
  barcodeStudio: string;
  receiptSettings: string;
  expenses: string;
  ownerAdmin: string;
  installIosTip: string;
}

export const STRINGS: Record<LangCode, Strings> = {
  en: {
    navDashboard: 'Home',
    navPos: 'POS',
    navInventory: 'Items',
    navBarcodes: 'Barcodes',
    navCustomers: 'Customers',
    navMore: 'More',
    startBilling: 'Start Billing',
    todaySales: "Today's Sales",
    netProfit: 'Net Profit',
    bills: 'Bills',
    lowStock: 'Low Stock',
    creditDue: 'Credit Due',
    signInGoogle: 'Sign in with Google',
    signOut: 'Sign Out',
    synced: 'Cloud Synced',
    addProduct: 'Add Item',
    save: 'Save',
    cancel: 'Cancel',
    delete: 'Delete',
    print: 'Print',
    pay: 'Pay & Print',
    total: 'Total',
    subtotal: 'Subtotal',
    discount: 'Discount',
    change: 'Change',
    balanceDue: 'Balance Due',
    cash: 'Cash',
    card: 'Card',
    bank: 'Bank',
    credit: 'Credit',
    walkIn: 'Walk-in Customer',
    barcodeStudio: 'Barcode Labels & Print',
    receiptSettings: 'Shop & Receipt Setup',
    expenses: 'Expenses',
    ownerAdmin: 'ZELVO Owner Admin',
    installIosTip: 'On iPhone/iPad: Tap Share → Add to Home Screen to install ZELVO app',
  },
  si: {
    navDashboard: 'මුල් පිටුව',
    navPos: 'බිල්',
    navInventory: 'භාණ්ඩ',
    navBarcodes: 'බාර්කෝඩ්',
    navCustomers: 'ගනුදෙනු',
    navMore: 'තවත්',
    startBilling: 'බිල් දාන්න',
    todaySales: 'අද විකුණුම්',
    netProfit: 'ශුද්ධ ලාභය',
    bills: 'බිල්පත්',
    lowStock: 'අඩු තොග',
    creditDue: 'ණය අයවිය යුතු',
    signInGoogle: 'Google ගිණුමෙන් පිවිසෙන්න',
    signOut: 'Sign Out වන්න',
    synced: 'Cloud Sync වී ඇත',
    addProduct: 'භාණ්ඩයක් එක් කරන්න',
    save: 'සුරකින්න',
    cancel: 'අවලංගු',
    delete: 'මකන්න',
    print: 'Print කරන්න',
    pay: 'ගෙවන්න & Print',
    total: 'මුළු මුදල',
    subtotal: 'එකතුව',
    discount: 'වට්ටම',
    change: 'ඉතිරි මුදල',
    balanceDue: 'හිඟ මුදල',
    cash: 'මුදල්',
    card: 'කාඩ්',
    bank: 'බැංකු',
    credit: 'ණය',
    walkIn: 'සාමාන්‍ය පාරිභෝගික',
    barcodeStudio: 'බාර්කෝඩ් ලේබල් & Print',
    receiptSettings: 'කඩේ සහ බිල් සැකසුම්',
    expenses: 'වියදම්',
    ownerAdmin: 'ZELVO Owner Admin',
    installIosTip: 'iPhone/iPad වල: Share → Add to Home Screen ඔබා ZELVO ඇප් එක ස්ථාපනය කරගන්න',
  },
  ta: {
    navDashboard: 'முகப்பு',
    navPos: 'பில்',
    navInventory: 'பொருள்',
    navBarcodes: 'பார்கோடு',
    navCustomers: 'வாடிக்.',
    navMore: 'மேலும்',
    startBilling: 'பில் போடு',
    todaySales: 'இன்றைய விற்பனை',
    netProfit: 'நிகர லாபம்',
    bills: 'பில்கள்',
    lowStock: 'குறைந்த இருப்பு',
    creditDue: 'கடன் நிலுவை',
    signInGoogle: 'Google உடன் உள்நுழைக',
    signOut: 'வெளியேறு',
    synced: 'Cloud Sync ஆனது',
    addProduct: 'பொருள் சேர்',
    save: 'சேமி',
    cancel: 'ரத்து',
    delete: 'நீக்கு',
    print: 'Print',
    pay: 'கட்டணம் & Print',
    total: 'மொத்தம்',
    subtotal: 'கூட்டுத்தொகை',
    discount: 'தள்ளுபடி',
    change: 'மீதம்',
    balanceDue: 'நிலுவை',
    cash: 'ரொக்கம்',
    card: 'அட்டை',
    bank: 'வங்கி',
    credit: 'கடன்',
    walkIn: 'நேரடி வாடிக்கையாளர்',
    barcodeStudio: 'பார்கோடு லேபிள் & Print',
    receiptSettings: 'கடை & ரசீது அமைப்பு',
    expenses: 'செலவுகள்',
    ownerAdmin: 'ZELVO Owner Admin',
    installIosTip: 'iPhone/iPad-ல் Share → Add to Home Screen தட்டி ZELVO சேர்க்கவும்',
  },
};
