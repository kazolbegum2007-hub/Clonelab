package com.clonelab.app.util

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import com.clonelab.app.app.App

/**
 *
 * @Description:
 * @Author: wukaicheng
 * @CreateDate: 2021/5/2 0:13
 */
var toastImpl:Toast? = null

fun Context.toast(msg:String){
    toastImpl?.cancel()
    // AuditFix MEM-14: the static Toast must not retain an Activity.
    toastImpl = Toast.makeText(applicationContext,msg,Toast.LENGTH_SHORT)
    toastImpl?.show()
}

fun toast(msg: String){
    App.getContext().toast(msg)
}

fun toast(@StringRes msgID:Int){
    toast(getString(msgID))
}