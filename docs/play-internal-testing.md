# Play and device verification

Use a disposable test budget and a licensed Google Play test account. The checks below require Play Console access and a device. They have not been run by the local JVM suite.

## Before testing

1. Verify the package name, upload certificate, target SDK, version code and signed bundle against the intended Play app. Use the established signing process.
2. In Play Console, configure the existing monthly and yearly subscriptions and lifetime one-time product. Confirm their base plans, offers and regional availability.
3. Add a license tester and an internal-testing release. Install from the Play testing link using that account. Confirm the Play Store shows the intended account.
4. Use Play test payment methods. Avoid real purchases. Keep any product changes confined to the intended test setup.

## Purchase and recovery

- Open Settings, then Gig Budget Pro. Confirm each displayed price, trial, billing period and renewal term matches the Play purchase sheet. Cancel once and verify access remains unchanged.
- Complete each test subscription and the lifetime purchase on separate appropriate test accounts. Check that the gated features unlock and that lifetime access takes precedence.
- Test a pending payment and verify it grants no new access. Complete or cancel it through Play test controls and reopen the app.
- Restore purchases after reinstalling on the same account. Switch accounts and check that the app updates only after a complete successful ownership query. Disconnect the network and confirm the last known access remains available.
- Exercise accelerated subscription renewal, expiry and refund in Play testing. Reopen the app after each change and verify the resulting access. Confirm acknowledgement succeeds in Play and inspect local diagnostics if it fails.
- Open Manage Google Play subscriptions for a subscription. Check the free, subscribed and lifetime screens. Verify all three gated entry points and manual backup access.

## Device and accessibility

- On a fresh install, restore a sealed file using its passphrase. Also test a wrong passphrase, a failed save, a backup round trip and an upgrade retaining old restore points.
- Test no grace, active grace, expired grace, a partial payment, a skipped night and an overnight shift across the cutoff. Compare Tonight, Plan, Money, notifications and the widget at the same time.
- Deny and re-enable notification permission. Reboot, change time zone and verify reminders do not alternate between the same bills.
- Enable the app lock. Check recents, screenshots, notifications, tiles, widgets, shortcuts, imports and restore. Confirm device credentials are required for sensitive actions.
- Check English and Spanish, light and dark themes, 320–360 dp widths, large text, TalkBack order, touch targets, keyboard overlap and mounted landscape.
- Verify support and privacy links and the accuracy of store disclosures. Review the current Play policy and financial-feature declarations before submitting.
