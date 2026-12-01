package com.clonelab.app.util

import com.clonelab.app.data.AppsRepository
import com.clonelab.app.data.FakeLocationRepository
import com.clonelab.app.data.GmsRepository
import com.clonelab.app.data.XpRepository
import com.clonelab.app.view.apps.AppsFactory
import com.clonelab.app.view.fake.FakeLocationFactory
import com.clonelab.app.view.gms.GmsFactory
import com.clonelab.app.view.list.ListFactory
import com.clonelab.app.view.xp.XpFactory

/**
 *
 * @Description:
 * @Author: wukaicheng
 * @CreateDate: 2021/4/29 22:38
 */
object InjectionUtil {

    private val appsRepository = AppsRepository()

    private val xpRepository = XpRepository()

    private val gmsRepository = GmsRepository()

    private val fakeLocationRepository = FakeLocationRepository()

    fun getAppsFactory() : AppsFactory {
        return AppsFactory(appsRepository)
    }

    fun getListFactory(): ListFactory {
        return ListFactory(appsRepository)
    }

    fun getXpFactory():XpFactory{
        return XpFactory(xpRepository)
    }

    fun getGmsFactory():GmsFactory{
        return GmsFactory(gmsRepository)
    }

    fun getFakeLocationFactory():FakeLocationFactory{
        return FakeLocationFactory(fakeLocationRepository)
    }
}