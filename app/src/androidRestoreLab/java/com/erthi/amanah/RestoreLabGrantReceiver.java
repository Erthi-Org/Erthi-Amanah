package com.erthi.amanah;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;

public final class RestoreLabGrantReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String target = "com.erthi.amanah.debug";
        Uri archive = DocumentsContract.buildDocumentUri(
            RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.ARCHIVE);
        Uri partial = DocumentsContract.buildDocumentUri(
            RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.PARTIAL);
        Uri interrupted = DocumentsContract.buildDocumentUri(
            RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.INTERRUPTED);
        int read = Intent.FLAG_GRANT_READ_URI_PERMISSION;
        String operation = intent.getStringExtra("operation");
        if ("grant".equals(operation)) {
            context.grantUriPermission(target, archive, read);
            context.grantUriPermission(target, partial, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            context.grantUriPermission(target, interrupted, read);
        } else if ("grant-removable".equals(operation)) {
            Uri destination = DocumentsContract.buildDocumentUri(
                RestoreLabDocumentsProvider.AUTHORITY, RestoreLabDocumentsProvider.REMOVABLE);
            context.grantUriPermission(target, destination, read | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } else if ("revoke".equals(operation)) {
            context.revokeUriPermission(target, archive, read);
        } else {
            return;
        }
        setResultCode(Activity.RESULT_OK);
    }
}
