package com.siproxygo.utils;

import android.Manifest;
import android.content.pm.PackageManager;
import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PermissionUtilsTest {

    @Test
    public void onlyOptionalDeniedIsAllGranted() {
        final var result =
                PermissionUtils.removeOptionalRtpPermissions(
                        new String[] {Manifest.permission.BLUETOOTH_CONNECT},
                        new int[] {PackageManager.PERMISSION_DENIED});
        Assert.assertTrue(PermissionUtils.allGranted(result.grantResults()));
    }

    @Test
    public void grantedResultsAreAllGranted() {
        Assert.assertTrue(
                PermissionUtils.allGranted(
                        new int[] {
                            PackageManager.PERMISSION_GRANTED, PackageManager.PERMISSION_GRANTED
                        }));
    }

    @Test
    public void oneDeniedIsNotAllGranted() {
        Assert.assertFalse(
                PermissionUtils.allGranted(
                        new int[] {
                            PackageManager.PERMISSION_GRANTED, PackageManager.PERMISSION_DENIED
                        }));
    }
}
