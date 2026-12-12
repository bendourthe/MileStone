package com.bendourthe.milestone.searchbenchmark;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Intent;
import android.os.ParcelFileDescriptor;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.FileInputStream;
import java.util.UUID;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Purchase recommendation timing (plan v0.8.0 T018). scripts/purchase_benchmark.py runs it alone with a purchase_run_id;
 * the platform profile's Search benchmark run also runs it with that run's run_id, so the gate is enforced on every
 * platform run and never shows as skipped. The Search test and its script are unchanged.
 */
@RunWith(AndroidJUnit4.class)
public class PurchaseBenchmarkTest {
 @Test public void purchaseResultDrawsWithinTwoHundredMillisecondsAtP95() throws Exception {
  String id = InstrumentationRegistry.getArguments().getString("purchase_run_id");
  if (id == null) id = InstrumentationRegistry.getArguments().getString("run_id");
  assertNotNull("Use scripts/purchase_benchmark.py or scripts/validate.py --profile platform", id);
  final String runId = id;
  var inst = InstrumentationRegistry.getInstrumentation();
  var ctx = inst.getContext();
  assertTrue("Benchmark controller is emulator-only", android.os.Build.HARDWARE.contains("ranchu") || android.os.Build.HARDWARE.contains("goldfish"));
  assertEquals(UUID.fromString(id).toString(), id);
  var targetInfo = ctx.getPackageManager().getApplicationInfo("com.bendourthe.milestone.benchmark", 0);
  assertEquals(0, targetInfo.flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE);
  try (ParcelFileDescriptor fd = inst.getUiAutomation().executeShellCommand("cmd package compile -f -m speed com.bendourthe.milestone.benchmark"); FileInputStream input = new FileInputStream(fd.getFileDescriptor())) {
   assertEquals("Benchmark target compilation must succeed", "Success", new String(readBytes(input), java.nio.charset.StandardCharsets.UTF_8).trim());
  }
  Intent intent = new Intent().setComponent(new ComponentName("com.bendourthe.milestone.benchmark", "com.bendourthe.milestone.ui.purchase.PurchaseBenchmarkActivity"))
   .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("run_id", id);
  var completed = new java.util.concurrent.CountDownLatch(1);
  android.content.BroadcastReceiver receiver = new android.content.BroadcastReceiver() {
   @Override public void onReceive(android.content.Context context, Intent notification) {
    if (runId.equals(notification.getStringExtra("run_id"))) completed.countDown();
   }
  };
  var filter = new android.content.IntentFilter("com.bendourthe.milestone.searchbenchmark.PURCHASE_COMPLETE");
  if (android.os.Build.VERSION.SDK_INT >= 33) {
   ctx.registerReceiver(receiver, filter, "com.bendourthe.milestone.benchmark.PROBE", null, android.content.Context.RECEIVER_EXPORTED);
  } else {
   ctx.registerReceiver(receiver, filter, "com.bendourthe.milestone.benchmark.PROBE", null);
  }
  JSONObject result;
  try {
   ctx.startActivity(intent);
   assertTrue("Target completion signal missing", completed.await(180, java.util.concurrent.TimeUnit.SECONDS));
   String path = "/sdcard/Download/MileStonePurchaseProbe/purchase-" + id + ".json";
   try (ParcelFileDescriptor fd = inst.getUiAutomation().executeShellCommand("cat " + path); FileInputStream input = new FileInputStream(fd.getFileDescriptor())) {
    result = new JSONObject(new String(readBytes(input), java.nio.charset.StandardCharsets.UTF_8));
   }
  } finally {
   ctx.unregisterReceiver(receiver);
   try (ParcelFileDescriptor fd = inst.getUiAutomation().executeShellCommand("am force-stop com.bendourthe.milestone.benchmark"); FileInputStream input = new FileInputStream(fd.getFileDescriptor())) { readBytes(input); }
  }
  assertEquals(id, result.getString("run_id"));
  assertFalse(result.getBoolean("debuggable"));
  assertTrue("Scenario completion: " + result.optString("error_type"), result.getBoolean("complete"));
  assertEquals("purchase-input-to-result-v1", result.getString("scenario_contract"));
  assertEquals(100, result.getInt("owned_instances")); assertEquals(2000, result.getInt("offers"));
  assertEquals(30, result.getInt("samples")); assertEquals(3, result.getInt("warmups"));
  android.util.Log.i("MileStonePurchaseProbe", "result run_id=" + id + " p95_ms=" + result.getDouble("p95_ms"));
  assertTrue("Input-to-result p95=" + result.getDouble("p95_ms"), result.getDouble("p95_ms") <= 200.0);
 }

 private static byte[] readBytes(java.io.InputStream input) throws java.io.IOException {
  var output = new java.io.ByteArrayOutputStream();
  byte[] buffer = new byte[8192]; int count;
  while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
  return output.toByteArray();
 }
}
