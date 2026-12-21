#include <jni.h>
#include <stdlib.h>

struct go_string { const char *str; long n; };
extern void suzgecAyar(int acik, int dot, int uid, long long dilim);
extern int suzgecListe(struct go_string s);
extern void suzgecKural(struct go_string s);
extern void suzgecDosya(struct go_string s);
extern char *suzgecDurum(long long sonra);
extern void suzgecKaydet(int temizle);
extern int suzgecDene(struct go_string s);

#define AD(x) Java_app_perde_vpn_core_filter_NativeFilter_##x
#define METIN(e, j) \
	const char *c_ = (*e)->GetStringUTFChars(e, j, 0); \
	if (!c_) return; \
	struct go_string g_ = { c_, (*e)->GetStringUTFLength(e, j) }
#define BIRAK(e, j) (*e)->ReleaseStringUTFChars(e, j, c_)

static JavaVM *g_vm;
static jclass g_sinif;
static jmethodID g_uid;

JNIEXPORT jboolean JNICALL AD(kur)(JNIEnv *env, jclass c)
{
	if (g_sinif) return JNI_TRUE;
	if ((*env)->GetJavaVM(env, &g_vm) != JNI_OK) return JNI_FALSE;
	jmethodID m = (*env)->GetStaticMethodID(env, c, "uidBul", "(ILjava/lang/String;ILjava/lang/String;I)I");
	if (!m) { (*env)->ExceptionClear(env); return JNI_FALSE; }
	g_uid = m;
	g_sinif = (*env)->NewGlobalRef(env, c);
	return JNI_TRUE;
}

int suzgecUid(int proto, const char *kay, int kayP, const char *hed, int hedP)
{
	JNIEnv *env = NULL;
	int bagli = 0, uid = -1;
	if (!g_sinif) return -1;
	jint r = (*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6);
	if (r == JNI_EDETACHED) {
		if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) return -1;
		bagli = 1;
	} else if (r != JNI_OK) {
		return -1;
	}
	if ((*env)->PushLocalFrame(env, 4) == 0) {
		jstring k = (*env)->NewStringUTF(env, kay), h = (*env)->NewStringUTF(env, hed);
		if (k && h) uid = (*env)->CallStaticIntMethod(env, g_sinif, g_uid, proto, k, kayP, h, hedP);
		(*env)->PopLocalFrame(env, NULL);
	}
	if ((*env)->ExceptionCheck(env)) { (*env)->ExceptionClear(env); uid = -1; }
	if (bagli) (*g_vm)->DetachCurrentThread(g_vm);
	return uid;
}

JNIEXPORT void JNICALL AD(ayar)(JNIEnv *env, jclass c, jboolean acik, jboolean dot, jint uid, jlong dilim)
{
	suzgecAyar(acik, dot, uid, dilim);
}

JNIEXPORT jint JNICALL AD(liste)(JNIEnv *env, jclass c, jstring s)
{
	const char *m = (*env)->GetStringUTFChars(env, s, 0);
	if (!m) return -1;
	jint n = suzgecListe((struct go_string){ m, (*env)->GetStringUTFLength(env, s) });
	(*env)->ReleaseStringUTFChars(env, s, m);
	return n;
}

JNIEXPORT void JNICALL AD(kural)(JNIEnv *env, jclass c, jstring s) { METIN(env, s); suzgecKural(g_); BIRAK(env, s); }
JNIEXPORT void JNICALL AD(dosya)(JNIEnv *env, jclass c, jstring s) { METIN(env, s); suzgecDosya(g_); BIRAK(env, s); }
JNIEXPORT void JNICALL AD(kaydet)(JNIEnv *env, jclass c, jboolean temizle) { suzgecKaydet(temizle); }

JNIEXPORT jstring JNICALL AD(durum)(JNIEnv *env, jclass c, jlong sonra)
{
	char *m = suzgecDurum(sonra);
	if (!m) return NULL;
	jstring s = (*env)->NewStringUTF(env, m);
	free(m);
	return s;
}

JNIEXPORT jint JNICALL AD(dene)(JNIEnv *env, jclass c, jstring s)
{
	const char *m = (*env)->GetStringUTFChars(env, s, 0);
	if (!m) return 0;
	jint n = suzgecDene((struct go_string){ m, (*env)->GetStringUTFLength(env, s) });
	(*env)->ReleaseStringUTFChars(env, s, m);
	return n;
}
