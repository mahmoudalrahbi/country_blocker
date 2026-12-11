package com.mahmoudalrahbi.countryblocker

import android.content.Context
import android.net.Uri
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telephony.TelephonyManager
import android.util.Log
import java.util.Locale

class CallBlockingService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val rawPhoneNumber = callDetails.handle?.schemeSpecificPart ?: return
        
        // Use Uri.decode instead of URLDecoder to preserve '+' 
        // (URLDecoder treats '+' as space)
        var phoneNumber = Uri.decode(rawPhoneNumber).trim()
        
        // Remove 'tel:' if present
        if (phoneNumber.startsWith("tel:")) {
            phoneNumber = phoneNumber.substring(4)
        }
        
        Log.d("CountryBlocker", "Incoming call detected: $phoneNumber")

        if (shouldBlock(phoneNumber)) {
            Log.d("CountryBlocker", "Blocking call from: $phoneNumber")
            val response = CallResponse.Builder()
                .setDisallowCall(true)
                .setRejectCall(true)
                .setSkipCallLog(false)
                .setSkipNotification(true)
                .build()
            
            respondToCall(callDetails, response)
        } else {
            Log.d("CountryBlocker", "Allowing call from: $phoneNumber")
            val response = CallResponse.Builder()
                .setDisallowCall(false) // Allow
                .build()
            respondToCall(callDetails, response)
        }
    }

    private fun shouldBlock(number: String): Boolean {
         Log.e("CountryBlocker", "==============shouldBlock called with number: $number ==============")
        // Read directly from Shared Preferences used by Flutter
        val prefs = getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
        
        // 1. GLOBAL SWITCH CHECK
        // Default to true if not found to be safe, but app initializes it.
        val isGlobalBlockingEnabled = prefs.getBoolean("flutter.blocking_enabled", true)
        if (!isGlobalBlockingEnabled) {
            // If global switch is OFF, allow everything
             Log.e("CountryBlocker", "=====Global blocking is disabled. Allowing all calls.")
            return false
        }
        
        val blockedJsonString = prefs.getString("flutter.blocked_countries_simple", null) ?: return false
        
        var defaultRegion = "US" // Fallback
        
        // Try to get user's current region from SIM or Network
        try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            val simCountry = tm.simCountryIso
            if (!simCountry.isNullOrEmpty()) {
                defaultRegion = simCountry.uppercase(Locale.getDefault())
            } else {
                val networkCountry = tm.networkCountryIso
                if (!networkCountry.isNullOrEmpty()) {
                    defaultRegion = networkCountry.uppercase(Locale.getDefault())
                }
            }
        } catch (e: Exception) {
            Log.e("CountryBlocker", "Error getting default region", e)
        }

        val rules = try {
            parseEnabledRules(blockedJsonString)
        } catch (e: org.json.JSONException) {
            Log.e("CountryBlocker", "Error parsing blocked list", e)
            return false
        }

        val match = CallMatcher().findMatch(number, defaultRegion, rules) ?: return false

        val countryName = match.regionCode?.let { Locale("", it).displayCountry } ?: "Unknown"
        saveBlockedCall(number, match.countryCode, countryName, 3)
        Log.d("CountryBlocker", "Blocked call matched: code=${match.countryCode}, country=$countryName")
        return true
    }

    private fun parseEnabledRules(blockedJson: String): List<BlockRule> {
        val jsonArray = org.json.JSONArray(blockedJson)
        return (0 until jsonArray.length())
            .map { jsonArray.getJSONObject(it) }
            .filter { it.optBoolean("isEnabled", true) }
            .map {
                BlockRule(
                    phoneCode = it.optString("phoneCode"),
                    isCustom = it.optString("isoCode", CUSTOM_RULE_ISO_CODE) == CUSTOM_RULE_ISO_CODE,
                )
            }
    }

    companion object {
        /** Placeholder the Flutter app stores as `isoCode` for rules typed in by the user. */
        private const val CUSTOM_RULE_ISO_CODE = "UNKNOWN"

        fun normalizeForPrefixMatch(number: String): String = CallMatcher.normalizeForPrefixMatch(number)
    }

    private fun saveBlockedCall(phoneNumber: String, countryCode: String, countryName: String, reason: Int) {
        try {
            val prefs = getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            val logsKey = "flutter.blocked_call_logs_native"
            
            // Get existing logs
            val existingJson = prefs.getString(logsKey, "[]")
            val jsonArray = org.json.JSONArray(existingJson)
            
            // Create new log entry
            val newLog = org.json.JSONObject()
            newLog.put("phoneNumber", phoneNumber)
            newLog.put("countryName", countryName) // We might not have this easily in native, will try best effort
            newLog.put("countryCode", countryCode)
            newLog.put("reason", reason)
            newLog.put("timestamp", java.time.ZonedDateTime.now().format(java.time.format.DateTimeFormatter.ISO_INSTANT))
            newLog.put("customReasonText", null)

            // Add to beginning of list (newest first)
            // JSONArray doesn't support adding at index 0 easily, so we might need to reconstruction
            // Or just add to end and sort in Flutter. Let's add to end for simplicity and sort in Flutter if needed,
            // but normally logs are append-only.
            // Actually, for "recent calls", we want newest first. 
            // Let's create a new array, add new item, then add all old items.
            val newArray = org.json.JSONArray()
            newArray.put(newLog)
            for (i in 0 until jsonArray.length()) {
                newArray.put(jsonArray.get(i))
            }
            
            // Limit log size (Optional, e.g. 100 items)
            // if (newArray.length() > 100) ...

            // Save back
            prefs.edit().putString(logsKey, newArray.toString()).apply()
            
        } catch (e: Exception) {
            Log.e("CountryBlocker", "Error saving blocked call log", e)
        }
    }
}
