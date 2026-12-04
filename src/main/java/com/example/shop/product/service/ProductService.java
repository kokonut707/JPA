package com.example.shop.product.service;

import com.example.shop.common.exception.BusinessException;
import com.example.shop.common.exception.ErrorCode;
import com.example.shop.common.response.PageResponse;
import com.example.shop.product.domain.Product;
import com.example.shop.product.domain.ProductStatus;
import com.example.shop.product.domain.Stock;
import com.example.shop.product.dto.ProductCreateRequest;
import com.example.shop.product.dto.ProductResponse;
import com.example.shop.product.dto.ProductUpdateRequest;
import com.example.shop.product.repository.ProductRepository;
import com.example.shop.product.repository.StockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProductService {

    private final ProductRepository productRepository;
    private final StockRepository stockRepository;

    @Transactional
    public ProductResponse create(ProductCreateRequest req) {
        Product product = productRepository.save(Product.create(req.name(), req.price()));
        Stock stock = stockRepository.save(Stock.create(product.getId(), req.initialStock()));
        return ProductResponse.of(product, stock.getQuantity());
    }

    public ProductResponse get(Long id) {
        Product product = findProduct(id);
        return ProductResponse.of(product, findQuantity(id));
    }

    public PageResponse<ProductResponse> search(String keyword, Pageable pageable) {
        Page<Product> page = (keyword == null || keyword.isBlank())
                ? productRepository.findByStatus(ProductStatus.ON_SALE, pageable)
                : productRepository.findByStatusAndNameContainingIgnoreCase(
                ProductStatus.ON_SALE, keyword.trim(), pageable);

        // 재고는 한 번의 IN 쿼리로 가져와 N+1을 피한다
        List<Long> ids = page.getContent().stream().map(Product::getId).toList();
        Map<Long, Integer> stockMap = ids.isEmpty()
                ? Map.of()
                : stockRepository.findByProductIdIn(ids).stream()
                .collect(Collectors.toMap(Stock::getProductId, Stock::getQuantity));

        return PageResponse.from(page.map(
                p -> ProductResponse.of(p, stockMap.getOrDefault(p.getId(), 0))));
    }

    @Transactional
    public ProductResponse update(Long id, ProductUpdateRequest req) {
        Product product = findProduct(id);
        product.update(req.name(), req.price(), req.status());   // dirty checking issues the UPDATE
        return ProductResponse.of(product, findQuantity(id));
    }

    @Transactional
    public void hide(Long id) {
        findProduct(id).hide();
    }

    private Product findProduct(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.PRODUCT_NOT_FOUND));
    }

    private int findQuantity(Long productId) {
        return stockRepository.findByProductId(productId).map(Stock::getQuantity).orElse(0);
    }
}