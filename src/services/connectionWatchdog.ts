import {
  CarLinkState,
  ConnectionIssue,
  GpsPosition,
  ObdConnectionState,
  PermissionItem,
} from '../types/automotive';

export interface WatchdogInputs {
  carLinkState: CarLinkState;
  obdState: ObdConnectionState;
  demoMode: boolean;
  gps: GpsPosition;
  online: boolean;
  permissions: PermissionItem[];
}

export function evaluateConnectionIssues(input: WatchdogInputs): ConnectionIssue[] {
  const issues: ConnectionIssue[] = [];

  // 1. USB / Android Auto / CarbitLink Projection Link
  if (input.carLinkState === 'carbitlink_conflict') {
    issues.push({
      id: 'issue-carbitlink-conflict',
      channel: 'usb_link',
      severity: 'critical',
      titleAr: 'تعارض فتح تلقائي مع CarbitLink EasyConnection',
      titleEn: 'CarbitLink EasyConnection Auto-Launch Conflict',
      causeAr:
        'تطبيق CarbitLink مضبوط كتطبيق افتراضي لكابل USB ويمنع ظهور نافذة اختيار Proton Saga Cockpit.',
      causeEn:
        'CarbitLink is still set as the default USB accessory handler, blocking the Proton Saga Cockpit chooser.',
      fixLabelAr: 'إعادة ضبط الربط وفتح الدليل',
      fixLabelEn: 'Reset Link & Open Guide',
      fixAction: 'fix_usb_link',
    });
  } else if (input.carLinkState === 'cable_charge_only') {
    issues.push({
      id: 'issue-charge-cable',
      channel: 'usb_link',
      severity: 'critical',
      titleAr: 'تم اكتشاف كابل USB للشحن فقط (بدون نقل بيانات)',
      titleEn: 'Charge-Only USB Cable Detected (No Data Lines)',
      causeAr:
        'شاشة Proton Saga لم تستجب لبروتوكول AOA USB لأن الكابل لا يدعم نقل البيانات أو منفذ USB غير محكم.',
      causeEn:
        'Proton Saga head unit did not respond to USB AOA handshake — cable may be charge-only or loose.',
      fixLabelAr: 'فحص وإعادة الاتصال عبر Wi-Fi / USB',
      fixLabelEn: 'Retry USB / Wireless Bridge',
      fixAction: 'fix_usb_link',
    });
  } else if (input.carLinkState === 'disconnected') {
    issues.push({
      id: 'issue-usb-disconnected',
      channel: 'usb_link',
      severity: 'warning',
      titleAr: 'انقطع الاتصال بين الهاتف وشاشة السيارة',
      titleEn: 'Phone-to-Head Unit Link Disconnected',
      causeAr:
        'تم فقدان اتصال Android Auto / CarbitLink. تأكد من تشغيل Head Unit Server أو توصيل كابل USB.',
      causeEn:
        'Android Auto / CarbitLink bridge dropped. Check USB cable or restart Head Unit Reloaded server.',
      fixLabelAr: 'إعادة ربط الشاشة تلقائياً',
      fixLabelEn: 'Auto-Reconnect Head Unit',
      fixAction: 'fix_usb_link',
    });
  }

  // 2. OBD2 ELM327 Bluetooth Adapter
  if (!input.demoMode && input.obdState === 'disconnected') {
    issues.push({
      id: 'issue-obd-disconnected',
      channel: 'obd2',
      severity: 'warning',
      titleAr: 'محول OBD2 ELM327 غير متصل (التبديل لسرعة GPS)',
      titleEn: 'OBD2 ELM327 Disconnected (GPS Speed Fallback)',
      causeAr:
        'لم يستجب محول البلوتوث ELM327 على بروتوكول SPP. قراءات RPM وحرارة المحرك متوقفة مؤقتاً.',
      causeEn:
        'ELM327 Bluetooth SPP adapter did not respond. Live RPM and coolant temperature are paused.',
      fixLabelAr: 'إعادة الاتصال التلقائي بـ ELM327',
      fixLabelEn: 'Auto-Reconnect ELM327',
      fixAction: 'reconnect_obd',
    });
  }

  // 3. GPS Satellite Lock & Accuracy
  if (!input.gps.locked || input.gps.accuracyMeters > 60) {
    issues.push({
      id: 'issue-gps-weak',
      channel: 'gps',
      severity: 'warning',
      titleAr: !input.gps.locked
        ? 'تم فقدان إشارة GPS (نفق أو إشارة ضعيفة)'
        : `دقة إشارة GPS منخفضة (±${input.gps.accuracyMeters}م)`,
      titleEn: !input.gps.locked
        ? 'GPS Signal Lost (Tunnel or Weak Reception)'
        : `Low GPS Accuracy (±${input.gps.accuracyMeters}m)`,
      causeAr:
        'قد يتأخر تحديث موقع السيارة وتنبيهات الرادار وحد السرعة حتى استعادة إشارة الأقمار الصناعية.',
      causeEn:
        'Map tracking, speed limit lookups, and radar distance countdown may lag until GPS locks again.',
      fixLabelAr: 'إعادة تهيئة مستشعر GPS',
      fixLabelEn: 'Re-Acquire GPS Lock',
      fixAction: 'retry_gps',
    });
  }

  // 4. Network Connectivity (Overpass Speed Limits & Map Tiles)
  if (!input.online) {
    issues.push({
      id: 'issue-network-offline',
      channel: 'network',
      severity: 'warning',
      titleAr: 'لا يوجد اتصال بالإنترنت (الوضع غير المتصل نشط)',
      titleEn: 'No Internet Connection (Offline Fallback Active)',
      causeAr:
        'خرائط جوجل وتحديث حدود السرعة من Overpass تتطلب إنترنت؛ يعمل التطبيق الآن بالبيانات المخزنة مؤقتاً.',
      causeEn:
        'Live map tiles and Overpass speed limits require data; cached road limits and OBD2 remain active.',
      fixLabelAr: 'عرض خطوات الربط اللاسلكي',
      fixLabelEn: 'Open Connection Guide',
      fixAction: 'open_tutorial',
    });
  }

  // 5. Missing Android Permissions
  const missingPermissions = input.permissions.filter((p) => !p.granted);
  if (missingPermissions.length > 0) {
    const namesAr = missingPermissions.map((p) => p.titleAr).join('، ');
    const namesEn = missingPermissions.map((p) => p.titleEn).join(', ');
    issues.push({
      id: 'issue-permissions-missing',
      channel: 'permissions',
      severity: 'warning',
      titleAr: `صلاحيات ناقصة (${missingPermissions.length}) قد تسبب توقف بعض المزايا`,
      titleEn: `Missing ${missingPermissions.length} Permission(s) Affecting Features`,
      causeAr: `الصلاحيات غير الممنوحة: ${namesAr}.`,
      causeEn: `Disabled permissions: ${namesEn}.`,
      fixLabelAr: 'منح جميع الصلاحيات الآن',
      fixLabelEn: 'Grant All Permissions Now',
      fixAction: 'grant_permissions',
    });
  }

  return issues;
}
