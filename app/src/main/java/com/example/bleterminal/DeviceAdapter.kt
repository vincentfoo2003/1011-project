package com.example.bleterminal

import android.R
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

@SuppressLint("MissingPermission")
class DeviceAdapter(
    private val devices: List<BluetoothDevice>,
    private val onClick: (BluetoothDevice) -> Unit
) : RecyclerView.Adapter<DeviceAdapter.DeviceViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceViewHolder {
        // Use a simple built-in Android layout for each row in the list.
        // It has two lines of text, perfect for a device name and address.
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.simple_list_item_2, parent, false)
        return DeviceViewHolder(view)
    }

    override fun getItemCount(): Int = devices.size

    override fun onBindViewHolder(holder: DeviceViewHolder, position: Int) {
        val device = devices[position]
        holder.bind(device, onClick)
    }

    class DeviceViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val deviceNameView: TextView = itemView.findViewById(R.id.text1)
        private val deviceAddressView: TextView = itemView.findViewById(R.id.text2)

        fun bind(device: BluetoothDevice, onClick: (BluetoothDevice) -> Unit) {
            deviceNameView.text = device.name ?: "Unknown Device"
            deviceAddressView.text = device.address
            itemView.setOnClickListener { onClick(device) }
        }
    }
}
