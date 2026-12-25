# With its optimisation, R8 puts OkHttp's table of international names, three very long texts, inside
# the function that looks at the name of every server. Once Android compiles that function while the
# app is in use, it can fail outside Kotlin (SIGSEGV) and close the app. It closed one phone when
# connecting with Nextcloud. Kept apart, the table stays out of it. Others have seen the same:
# https://github.com/anomalyco/opencode-android/pull/262
-keep,allowobfuscation class okhttp3.internal.idn.** { *; }
