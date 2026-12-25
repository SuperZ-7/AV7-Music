package app.echo.local;

import android.app.Instrumentation;
import android.os.Bundle;

/** Offline tracklist checks. Only take UI screenshots on explicit request. */
public final class ImportChecks extends Instrumentation {
    private boolean checkUi;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        checkUi = args != null && "true".equals(args.getString("ui"));
        start();
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            TracklistChecks.run();
            if (checkUi) UiChecks.run(this);
            result.putString("checks", checkUi ? "tracklist and UI passed" : "tracklist passed");
            finish(android.app.Activity.RESULT_OK, result);
        } catch (Exception | AssertionError error) {
            result.putString("failure", error.getClass().getSimpleName());
            finish(android.app.Activity.RESULT_CANCELED, result);
        }
    }
}
