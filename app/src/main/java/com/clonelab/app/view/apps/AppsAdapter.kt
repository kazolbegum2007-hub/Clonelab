package com.clonelab.app.view.apps

import android.view.View
import android.view.ViewGroup
import cbfg.rvadapter.RVHolder
import cbfg.rvadapter.RVHolderFactory
import com.clonelab.app.R
import com.clonelab.app.bean.AppInfo
import com.clonelab.app.databinding.ItemAppBinding

/**
 *
 * @Description: 软件显示界面适配器
 * @Author: wukaicheng
 * @CreateDate: 2021/4/29 21:52
 */

class AppsAdapter(
    // Patch 114 item 8: live set of running package names for this
    // fragment's user, owned and refreshed by AppsFragment (UI thread
    // only). Read at bind time; a stopped app simply is not in it.
    private val runningPackages: Set<String>,
    private val onStopClick: (AppInfo) -> Unit
) : RVHolderFactory() {

    override fun createViewHolder(parent: ViewGroup?, viewType: Int, item: Any): RVHolder<out Any> {
        return AppsVH(inflate(R.layout.item_app,parent), runningPackages, onStopClick)
    }


    class AppsVH(
        itemView:View,
        private val runningPackages: Set<String>,
        private val onStopClick: (AppInfo) -> Unit
    ):RVHolder<AppInfo>(itemView){

        val binding = ItemAppBinding.bind(itemView)

        override fun setContent(item: AppInfo, isSelected: Boolean, payload: Any?) {
            binding.icon.setImageDrawable(item.icon)
            binding.name.text = item.name
            if(item.isXpModule){
                binding.cornerLabel.visibility = View.VISIBLE
            }else{
                binding.cornerLabel.visibility = View.INVISIBLE
            }
            // Patch 114 item 8: red stop button only while running.
            // Fail-open: any failure here hides the button and must
            // never break binding or the tile's launch tap.
            try {
                if (runningPackages.contains(item.packageName)) {
                    binding.stopButton.visibility = View.VISIBLE
                    // Clickable child consumes the tap, so it cannot
                    // also trigger the tile launch listener.
                    binding.stopButton.setOnClickListener { onStopClick(item) }
                } else {
                    binding.stopButton.visibility = View.GONE
                    binding.stopButton.setOnClickListener(null)
                }
            } catch (e: Throwable) {
                try {
                    binding.stopButton.visibility = View.GONE
                } catch (ignored: Throwable) {
                }
            }
        }

    }
}
