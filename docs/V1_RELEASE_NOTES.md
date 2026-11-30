# Wasiyyati 1.0 internal release notes

**حزمة قبول داخلية | Internal acceptance candidate**

يتيح وصيتي إدارة الوصايا النصية والملفات والخزنة والمستفيدين على الجهاز، ونسخ البيانات احتياطيًا عبر منتقي ملفات Android. احفظ عبارة مرور النسخة المحمولة منفصلة عنها. تتطلب النسخ المرتبطة بالجهاز مفاتيح التثبيت الأصلي.

Wasiyyati provides local text wills, documents, a password vault, beneficiary contacts and encrypted archives through the Android picker. Keep the passphrase for a portable archive separately. Device-bound archives require the original installation's keys.

## Stabilization

- Restore validates archive framing, the required keys and supported attachment envelopes before replacing local data. Recovery preserves the original set if interrupted before the database commits. Local restore can be cancelled before commit.
- Editing a vault record preserves imported recovery fields and its original creation time. PIN checks share a persisted retry budget. The existing session lock also applies after five minutes of foreground inactivity.
- The internal candidate uses synthetic data for upgrade, archive and device-acceptance testing. Test current audio and video capture and playback on approved hardware before public acceptance.
- Direct Drive is disabled in this candidate pending account and archive-continuity testing. Keep a retained installation and existing archives available if a prior Drive copy is your only backup. Android picker availability depends on the installed document provider.

Use the [user guide](USER-GUIDE.md), [acceptance scope](V1_RELEASE_SCOPE.md) and [verification instructions](../RELEASE.md).
