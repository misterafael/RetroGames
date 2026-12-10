# Firebase / Firestore foundation

- Firestore rules are deny-by-default.
- Only the verified owner account can create/manage invitations, approve/reject requests, and grant/revoke beta-admin records.
- An invitee can create only their own pending request, and only when a matching invitation exists for their verified email.
- Invite links do not grant beta access. Approval requires an owner-managed `betaAdmins/{uid}` record.
- This is a rules foundation, not the complete in-app workflow. The Android app still needs Firebase Authentication UI, invitation/request screens, approval controls, and deployment automation.
- Email delivery is not implemented here. Do not claim an invitation was sent until a trusted email-delivery mechanism is configured.
- Deploy these rules only after reviewing the Firebase project and verifying the owner account's email is verified.
