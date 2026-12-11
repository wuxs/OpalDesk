#include <jni.h>
#include <stdint.h>
#include <string.h>
#include "rs.h"

#define JNI_FEC(name) Java_io_github_lengsukq_opaldesk_daemon_stream_gamestream_GameStreamVideoFec_##name

/* Native nanors is the exact GameStream matrix used by the reference client.
 * One video session calls this serially. Bound all allocations by shard count/MTU. */
static int copy_shards(JNIEnv *env,jobjectArray input,uint8_t **shards,int count,int size) {
    for (int i=0;i<count;i++) {
        jbyteArray bytes=(jbyteArray)(*env)->GetObjectArrayElement(env,input,i);
        if (!bytes || (*env)->GetArrayLength(env,bytes)!=size) {
            if(bytes) (*env)->DeleteLocalRef(env,bytes);
            return 0;
        }
        (*env)->GetByteArrayRegion(env,bytes,0,size,(jbyte*)shards[i]);
        (*env)->DeleteLocalRef(env,bytes);
        if((*env)->ExceptionCheck(env))return 0;
    }
    return 1;
}

JNIEXPORT jboolean JNICALL JNI_FEC(encodeNative)(JNIEnv *env,jclass cls,jobjectArray data,jobjectArray parity,jint size) {
    (void)cls;
    if(!data||!parity||size<=0||size>1500)return JNI_FALSE;
    int ds=(*env)->GetArrayLength(env,data),ps=(*env)->GetArrayLength(env,parity);
    if(ds<1||ps<1||ds+ps>255)return JNI_FALSE;
    int stride=reed_solomon_padded_size(size);
    if(stride<size)return JNI_FALSE;
    uint8_t *storage=reed_solomon_aligned_alloc((size_t)stride*(ds+ps));
    if(!storage)return JNI_FALSE;
    uint8_t *shards[255];
    for(int i=0;i<ds+ps;i++)shards[i]=storage+(size_t)i*stride;
    reed_solomon *rs=reed_solomon_new(ds,ps);
    int ok=rs&&copy_shards(env,data,shards,ds,size)
        &&reed_solomon_encode(rs,shards,ds+ps,size)==0;
    if(ok)for(int i=0;i<ps;i++){
        jbyteArray out=(jbyteArray)(*env)->GetObjectArrayElement(env,parity,i);
        if(!out||(*env)->GetArrayLength(env,out)!=size){ok=0;if(out)(*env)->DeleteLocalRef(env,out);break;}
        (*env)->SetByteArrayRegion(env,out,0,size,(jbyte*)shards[ds+i]);
        (*env)->DeleteLocalRef(env,out);
        if((*env)->ExceptionCheck(env)){ok=0;break;}
    }
    reed_solomon_release(rs);
    reed_solomon_free(storage);
    return ok?JNI_TRUE:JNI_FALSE;
}

#ifndef __ANDROID__
/* Host-test-only independent decoder; never part of the Android sender. */
JNIEXPORT jboolean JNICALL JNI_FEC(verifyRecoveryNative)(JNIEnv *env,jclass cls,jobjectArray data,jobjectArray parity) {
    (void)cls;
    if(!data||!parity)return JNI_FALSE;
    int ds=(*env)->GetArrayLength(env,data),ps=(*env)->GetArrayLength(env,parity);
    if(ds<1||ps<1||ds+ps>255)return JNI_FALSE;
    jbyteArray first=(jbyteArray)(*env)->GetObjectArrayElement(env,data,0);
    if(!first)return JNI_FALSE;
    int size=(*env)->GetArrayLength(env,first);
    if(size<=0||size>1500){(*env)->DeleteLocalRef(env,first);return JNI_FALSE;}
    uint8_t expected[1500];
    (*env)->GetByteArrayRegion(env,first,0,size,(jbyte*)expected);
    (*env)->DeleteLocalRef(env,first);
    int stride=reed_solomon_padded_size(size);
    if(stride<size)return JNI_FALSE;
    uint8_t *storage=reed_solomon_aligned_alloc((size_t)stride*(ds+ps));
    if(!storage)return JNI_FALSE;
    uint8_t *shards[255],marks[255]={0};
    for(int i=0;i<ds+ps;i++)shards[i]=storage+(size_t)i*stride;
    reed_solomon *rs=reed_solomon_new(ds,ps);
    int ok=rs&&copy_shards(env,data,shards,ds,size)&&copy_shards(env,parity,shards+ds,ps,size);
    if(ok){
        memset(shards[0],0,size);marks[0]=1;
        ok=reed_solomon_decode(rs,shards,marks,ds+ps,size)==0&&memcmp(shards[0],expected,size)==0;
    }
    reed_solomon_release(rs);reed_solomon_free(storage);
    return ok?JNI_TRUE:JNI_FALSE;
}
#endif
