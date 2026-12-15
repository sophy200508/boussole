package fr.boussole.famille;

import android.app.role.RoleManager;
import android.net.Uri;
import android.telecom.Call;
import android.telecom.CallScreeningService;

/** Rejects explicitly listed incoming telephone numbers when Android grants the screening role. */
public final class IncomingCallService extends CallScreeningService {
    @Override
    public void onScreenCall(Call.Details details) {
        // Screening can also receive outgoing calls, but its response only controls incoming calls.
        if (details == null || details.getCallDirection() != Call.Details.DIRECTION_INCOMING) {
            return;
        }
        boolean blocked = false;
        try {
            RoleManager roles = getSystemService(RoleManager.class);
            Uri handle = details.getHandle();
            if (handle != null && "tel".equalsIgnoreCase(handle.getScheme())
                    && roles != null && roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)
                    && roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
                blocked = CallRules.matches(this, handle.getSchemeSpecificPart());
            }
        } catch (RuntimeException unavailable) {
            blocked = false;
        }

        // Exactly one local response. Leave Android's call log and notification visible.
        respondToCall(details, new CallResponse.Builder()
                .setDisallowCall(blocked)
                .setRejectCall(blocked)
                .setSkipCallLog(false)
                .setSkipNotification(false)
                .build());
    }
}
