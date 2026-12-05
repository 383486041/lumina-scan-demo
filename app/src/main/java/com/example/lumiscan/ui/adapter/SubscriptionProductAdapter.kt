package com.example.lumiscan.ui.adapter

import android.graphics.Paint
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.SubscriptionDto
import com.example.lumiscan.databinding.ItemSubscriptionCardBinding

class SubscriptionProductAdapter(
    private val onProductClick: (SubscriptionCardItem) -> Unit
) : RecyclerView.Adapter<SubscriptionProductAdapter.ProductViewHolder>() {

    data class SubscriptionCardItem(
        val product: SubscriptionDto.Product,
        val title: String = product.name.removePrefix("STANDARD").trim(),
        val renewalInfo: String? = null
    ) {
        val displayPrice: String
            get() = product.displayPrice

        val originalPrice: String?
            get() = product.displayOriginalPrice

        val promoTag: String?
            get() = product.displayBadge
    }

    companion object {
        private const val TAG = "SubscriptionAdapter"
    }

    private var items = listOf<SubscriptionCardItem>()
    private var selectedPosition = 0

    // 卡片背景
    private val cardBackground = R.drawable.bg_subscription_card
    private val cardBackgroundFirst = R.drawable.first_bg // 第一张卡片特殊背景

    fun setProducts(newProducts: List<SubscriptionDto.Product>) {
        Log.d(TAG, "setProducts called with ${newProducts.size} products")
        newProducts.forEachIndexed { index, product ->
            Log.d(
                TAG,
                "Product[$index]: id=${product.id}, productId=${product.productId}, name=${product.name}, period=${product.period}, userPurchaseCount=${product.userPurchaseCount}, displayPrice=${product.displayPrice}, displayOriginalPrice=${product.displayOriginalPrice}, activeOfferId=${product.activeOffer?.id}, activeOfferIdentifier=${product.activeOffer?.identifier}"
            )
        }
        setItems(newProducts.map { SubscriptionCardItem(product = it) })
    }

    fun setItems(newItems: List<SubscriptionCardItem>) {
        items = newItems
        selectedPosition = 0
        notifyDataSetChanged()
        // 默认选中第一个
        if (items.isNotEmpty()) {
            selectProduct(0)
        }
    }

    fun selectProduct(position: Int) {
        if (position in items.indices) {
            val oldPosition = selectedPosition
            selectedPosition = position
            notifyItemChanged(oldPosition)
            notifyItemChanged(selectedPosition)
            onProductClick(items[position])
        }
    }

    fun getSelectedItem(): SubscriptionCardItem? {
        return items.getOrNull(selectedPosition)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProductViewHolder {
        val binding = ItemSubscriptionCardBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ProductViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ProductViewHolder, position: Int) {
        holder.bind(items[position], position == selectedPosition, position)
    }

    override fun getItemCount() = items.size

    inner class ProductViewHolder(
        private val binding: ItemSubscriptionCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        init {
            binding.root.setOnClickListener {
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) {
                    selectProduct(position)
                }
            }
        }

        fun bind(item: SubscriptionCardItem, isSelected: Boolean, position: Int) {
            try {
                Log.d(TAG, "Binding product at position $position: ${item.title}")

                with(binding) {
                    // 设置卡片背景（选中的卡片用特殊背景）
                    val bg = if (isSelected) cardBackgroundFirst else cardBackground
                    flCardContainer.setBackgroundResource(bg)

                    // 设置选中状态的边框颜色（选中用红色，未选中用金色）
                    val strokeColor = if (isSelected) 0xFFD60000.toInt() else 0xFFD4A574.toInt()
                    cardContainer.strokeColor = strokeColor
                    cardContainer.strokeWidth = if (isSelected) 4 else 1

                    // 产品名称
                    tvProductTitle.text = item.title

                    // 价格处理：优先使用offer价格
                    val displayPriceStr = item.displayPrice
                    Log.d(
                        TAG,
                        "Product ${item.title} bind: productId=${item.product.productId}, displayPrice=$displayPriceStr, originalPrice=${item.originalPrice}, promoTag=${item.promoTag}, activeOfferId=${item.product.activeOffer?.id}, activeOfferIdentifier=${item.product.activeOffer?.identifier}"
                    )
                    val priceWithoutSymbol = displayPriceStr.replace("¥", "").replace("￥", "")
                    tvPrice.text = priceWithoutSymbol

                    // 原价（划线价）
                    val originalPriceStr = item.originalPrice
                    Log.d(TAG, "Product ${item.title} originalPrice: $originalPriceStr")
                    if (!originalPriceStr.isNullOrBlank() && originalPriceStr != displayPriceStr) {
                        tvOriginalPrice.text = originalPriceStr
                        tvOriginalPrice.paintFlags = tvOriginalPrice.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                        tvOriginalPrice.visibility = View.VISIBLE
                    } else {
                        tvOriginalPrice.visibility = View.GONE
                    }

                    // 周期单位
                    tvPeriodUnit.text = item.product.periodUnitText

                    // 促销标签 - 根据返回值显示
                    val badge = item.promoTag
                    if (!badge.isNullOrBlank()) {
                        tvPromoTag.text = badge
                        tvPromoTag.visibility = View.VISIBLE
                    } else {
                        tvPromoTag.visibility = View.GONE
                    }
                }

                Log.d(TAG, "Successfully bound product at position $position")
            } catch (e: Exception) {
                Log.e(TAG, "Error binding product at position $position", e)
            }
        }
    }
}
