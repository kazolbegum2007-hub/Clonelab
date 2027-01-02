package com.clonelab.app.bean

/**
 *
 * @Description:
 * @Author: BlackBox
 * @CreateDate: 2022/3/2 21:30
 */
data class GmsBean(val userID:Int,val userName:String,var isInstalledGms:Boolean)


// AuditFix UI-05: carry the resulting installed state so the UI sets it
// instead of toggling (a LiveData replay after rotation toggled it back).
data class GmsInstallBean(val userID: Int,val success:Boolean,val msg:String,val isInstalledGms:Boolean)