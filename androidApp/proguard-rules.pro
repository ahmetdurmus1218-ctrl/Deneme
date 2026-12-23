# Rick's own code stays whole: it is small next to the libraries, and the probes of the emulator test call into it.
-keep class io.github.ahmetdurmus1218.jarvis.** { *; }

# Engines written in C++ call back into these classes and look them, their fields and methods up by name. What R8 cannot
# see it must not remove.
-keep class com.google.ai.edge.** { *; }
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class ai.onnxruntime.** { *; }
-keep class org.kiwix.** { *; }
-keep class org.bytedeco.** { *; }
-keep class com.google.mediapipe.** { *; }
# Generated messages are read and written through their fields' names.
-keep class com.google.protobuf.** { *; }

# These find their own parts by reflection: PDF filters and fonts, the APK signer's ASN.1 fields, Zemberek's tables.
-keep class com.tom_roush.** { *; }
-keep class com.android.apksig.** { *; }
-keep class zemberek.** { *; }
-keep class org.antlr.v4.runtime.** { *; }

# The emulator probes borrow Kotlin's basics from the app under test (the app that is shipped is the app that is
# tested), so these stay whole: about 1 MB.
-keep class kotlin.* { *; }
-keep class kotlin.collections.** { *; }
-keep class kotlin.text.** { *; }
-keep class kotlin.io.** { *; }
-keep class kotlin.ranges.** { *; }
-keep class kotlin.sequences.** { *; }
-keep class kotlin.math.** { *; }
-keep class kotlin.comparisons.** { *; }
-keep class kotlin.enums.** { *; }
-keep class kotlin.jvm.functions.** { *; }
-keep class kotlin.jvm.internal.** { *; }
-keep class kotlin.coroutines.** { *; }
-keep class kotlinx.coroutines.BuildersKt* { *; }
-keep class kotlinx.coroutines.CoroutineScope { *; }
-keep class kotlinx.coroutines.flow.Flow { *; }
-keep class kotlinx.coroutines.flow.FlowCollector { *; }
-keep class kotlinx.coroutines.flow.FlowKt { *; }
