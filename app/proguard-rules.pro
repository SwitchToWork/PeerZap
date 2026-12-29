# PeerZap keeps its engine classes reachable by name from the manifest and
# from the notification / tile receivers.
-keep class com.peerzap.** { *; }
-keepattributes *Annotation*
