package com.example.solesense.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.solesense.data.repository.ProductRepository
import com.example.solesense.model.catalog.Brand
import com.example.solesense.model.catalog.ProductBadge
import com.example.solesense.model.catalog.ProductModel
import com.example.solesense.repository.BrandRepository
import com.example.solesense.utils.AssetConfig
import com.example.solesense.utils.DatabaseSeeder
import com.example.solesense.utils.NetworkConnectivityObserver
import com.example.solesense.utils.PromoBannerItem
import com.example.solesense.utils.UserSessionManager
import com.example.solesense.utils.toProductModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface HomeUiState {
    object Loading : HomeUiState
    data class Success(
        val banners: List<PromoBannerItem> = AssetConfig.DEFAULT_BANNERS,
        val brands: List<Brand> = emptyList(),
        val trendingProducts: List<ProductModel>,
        val newArrivals: List<ProductModel>,
        val recommendedProducts: List<ProductModel>
    ) : HomeUiState
    data class Error(val message: String) : HomeUiState
}

class HomeViewModel @JvmOverloads constructor(
    application: Application,
    private val repository: ProductRepository = ProductRepository(),
    private val brandRepository: BrandRepository = BrandRepository()
) : AndroidViewModel(application) {

    private val connectivityObserver = NetworkConnectivityObserver(application)
    val isOnline: StateFlow<Boolean> = connectivityObserver.isOnline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    init {
        fetchHomeData()
    }

    fun fetchHomeData(isForceRefresh: Boolean = false) {
        viewModelScope.launch {
            if (isForceRefresh) {
                _isRefreshing.value = true
            } else if (_uiState.value !is HomeUiState.Success) {
                _uiState.value = HomeUiState.Loading
            }

            if (UserSessionManager.currentUser.value?.role.equals("ADMIN", ignoreCase = true)) {
                try {
                    DatabaseSeeder().ensureRichCatalogSeeded()
                } catch (_: Exception) {}
            }

            val productsDeferred = async { repository.getProducts(isForceRefresh = isForceRefresh) }
            val brandsDeferred = async { brandRepository.getActiveBrands() }
            val bannersDeferred = async { AssetConfig.fetchGitHubIntroBanners() }

            val productsResult = productsDeferred.await()
            val brandsResult = brandsDeferred.await()
            val banners = bannersDeferred.await()

            if (productsResult.isSuccess) {
                val rawProducts = productsResult.getOrNull().orEmpty()
                val allProductModels = rawProducts.map { it.toProductModel() }
                val brands = brandsResult.getOrNull().orEmpty()

                // 1. THỊNH HÀNH (Trending): Sắp xếp theo số lượng đã bán (rawSoldCount) thực tế giảm dần, ưu tiên còn hàng
                val trendingList = allProductModels
                    .sortedWith(
                        compareBy<ProductModel> { it.isOutOfStock }
                            .thenByDescending { it.rawSoldCount }
                            .thenByDescending { it.rating }
                    )
                    .take(6)

                // 2. HÀNG MỚI VỀ (New Arrivals): Ưu tiên sản phẩm có nhãn NEW và các mẫu mới phát hành (lượt bán thấp/mới tạo)
                val newArrivalsList = allProductModels
                    .sortedWith(
                        compareBy<ProductModel> { it.isOutOfStock }
                            .thenByDescending { it.badge == ProductBadge.NEW }
                            .thenByDescending { it.createdAtSeconds }
                            .thenBy { it.rawSoldCount }
                    )
                    .take(6)

                // 3. GỢI Ý CHO BẠN (Recommended): Kết hợp điểm đánh giá cao (rating) và mức giảm giá tốt (discountPercent)
                val recommendedList = allProductModels
                    .sortedWith(
                        compareBy<ProductModel> { it.isOutOfStock }
                            .thenByDescending { it.rating * 20.0 + it.discountPercent }
                    )

                _uiState.value = HomeUiState.Success(
                    banners = banners,
                    brands = brands,
                    trendingProducts = trendingList,
                    newArrivals = newArrivalsList,
                    recommendedProducts = recommendedList
                )
            } else {
                val exception = productsResult.exceptionOrNull()
                if (!isForceRefresh || _uiState.value !is HomeUiState.Success) {
                    _uiState.value = HomeUiState.Error(
                        exception?.localizedMessage ?: "Không thể kết nối với máy chủ"
                    )
                }
            }

            _isRefreshing.value = false
        }
    }
}
