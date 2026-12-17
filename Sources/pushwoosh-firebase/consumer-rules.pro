# Consumer ProGuard rules for pushwoosh-firebase.

# PushwooshInitializer.initFirebaseInXamarinPlugin  Class.forName("com.pushwoosh.firebase.FirebaseInitializer")
-keep class com.pushwoosh.firebase.FirebaseInitializer { *; }

# orphan: kept until the next major, was PushRegistrarHelper reflection
-keep class com.pushwoosh.firebase.internal.registrar.FcmRegistrar { *; }

# firebase-components 18.0.0 (brought by this module's firebase-messaging) keeps registrars without
# members, so under AGP 9 strict keep rules R8 drops the constructors of FirebaseInstallationsKtxRegistrar
# and FirebaseMessagingKtxRegistrar, and ComponentDiscovery logs "Could not instantiate" on every start.
# Token, registration and push work without this rule; the effect of the missing registrars is not
# established. Drop this rule once the Firebase the module brings ships a rule with the constructor.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
