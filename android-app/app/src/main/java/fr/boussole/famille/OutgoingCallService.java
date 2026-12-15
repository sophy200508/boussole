package fr.boussole.famille;

import android.app.role.RoleManager;
import android.net.Uri;
import android.telecom.CallRedirectionService;
import android.telecom.PhoneAccountHandle;
import android.telephony.TelephonyManager;

/** Handles only ordinary telephone calls forwarded by Android's selected redirection role. */
public final class OutgoingCallService extends CallRedirectionService {
    @Override
    public void onPlaceCall(Uri handle, PhoneAccountHandle account,
                            boolean allowInteractiveResponse) {
        boolean blocked = false;
        try {
            RoleManager roles = getSystemService(RoleManager.class);
            TelephonyManager telephony = getSystemService(TelephonyManager.class);
            if (handle != null && "tel".equalsIgnoreCase(handle.getScheme())
                    && roles != null && roles.isRoleAvailable(RoleManager.ROLE_CALL_REDIRECTION)
                    && roles.isRoleHeld(RoleManager.ROLE_CALL_REDIRECTION)
                    && telephony != null && CallRules.isEnabled(this)) {
                String number = handle.getSchemeSpecificPart();
                // Android already excludes emergency calls from redirection. This extra check
                // deliberately fails open if emergency-number information is unavailable.
                if (number != null && !telephony.isEmergencyNumber(number)) {
                    blocked = CallRules.matches(this, number);
                }
            }
        } catch (RuntimeException unavailable) {
            blocked = false;
        }

        // Exactly one immediate response, without network, contact queries, or asynchronous work.
        // Telecom cancels unanswered outgoing calls after 5 seconds.
        if (blocked) cancelCall();
        else placeCallUnmodified();
    }
}
