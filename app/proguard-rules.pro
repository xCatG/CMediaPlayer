# SMBJ's event bus finds annotated handlers via reflection.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class com.hierynomus.smbj.** {
    @net.engio.mbassy.listener.Handler <methods>;
}
# JGSS is unavailable on Android. SMBJ selects its Android authenticator at runtime.
-dontwarn org.ietf.jgss.**

# SMBJ's three handlers use no MBassador EL conditions. Android omits the optional EL runtime.
-dontwarn javax.el.BeanELResolver
-dontwarn javax.el.ELContext
-dontwarn javax.el.ELResolver
-dontwarn javax.el.ExpressionFactory
-dontwarn javax.el.FunctionMapper
-dontwarn javax.el.ValueExpression
-dontwarn javax.el.VariableMapper
-keep @interface net.engio.mbassy.listener.Handler { *; }
# SubscriptionFactory invokes this constructor by reflection for @Handler's default invocation.
-keep class net.engio.mbassy.dispatch.ReflectiveHandlerInvocation {
    public <init>(net.engio.mbassy.subscription.SubscriptionContext);
}

# Both SDKs instantiate their manifest providers by class name.
-keep class com.cattailsw.mediaplayer.CastSenderOptions { public <init>(); }
-keep class com.cattailsw.mediaplayer.CastTvOptions { public <init>(); }
