package com.qinghe.paycloud.web;

import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.auth.RequirePermission;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.Result;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.MemberItemVo;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.MemberLevelAssignReq;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.MemberLevelUpdateReq;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.MemberLevelVo;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.MemberRechargeReq;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.MemberSaveReq;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.PageVo;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.ProductItemVo;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.ProductSaveReq;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.ProductStatusReq;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.ProductStoreVo;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.ProductStoresUpdateReq;
import com.qinghe.paycloud.dto.AdminMemberProductDtos.WalletTransactionVo;
import com.qinghe.paycloud.service.AdminMemberProductService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 管理后台 · 08 会员与商品（只读） */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminMemberProductController {

    private final AdminMemberProductService adminMemberProductService;

    public AdminMemberProductController(AdminMemberProductService adminMemberProductService) {
        this.adminMemberProductService = adminMemberProductService;
    }

    @GetMapping("/members")
    @RequirePermission("member:info:view")
    public Result<PageVo<MemberItemVo>> members(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String levelId,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.listMembers(keyword, levelId, status, page, pageSize));
    }

    @GetMapping("/member-levels")
    @RequirePermission("member:level:view")
    public Result<List<MemberLevelVo>> memberLevels() {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.listMemberLevels());
    }

    @GetMapping("/members/{id}/wallet-transactions")
    @RequirePermission("member:record:view")
    public Result<List<WalletTransactionVo>> walletTransactions(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.walletTransactions(id));
    }

    @GetMapping("/products")
    @RequirePermission("product:info:view")
    public Result<PageVo<ProductItemVo>> products(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer pageSize) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.listProducts(keyword, status, page, pageSize));
    }

    @GetMapping("/products/{id}/stores")
    @RequirePermission("product:store:view")
    public Result<List<ProductStoreVo>> productStores(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.productStores(id));
    }

    // ---------------- 会员写接口 ----------------

    @PostMapping("/members")
    @RequirePermission("member:info:edit")
    public Result<MemberItemVo> createMember(@RequestBody MemberSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.createMember(req));
    }

    @PutMapping("/members/{id}")
    @RequirePermission("member:info:edit")
    public Result<MemberItemVo> updateMember(@PathVariable String id, @RequestBody MemberSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.updateMember(id, req));
    }

    @DeleteMapping("/members/{id}")
    @RequirePermission("member:info:edit")
    public Result<MemberItemVo> deleteMember(@PathVariable String id) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.deleteMember(id));
    }

    @PostMapping("/members/{id}/recharge")
    @RequirePermission("member:balance:recharge")
    public Result<MemberItemVo> rechargeMember(@PathVariable String id, @RequestBody MemberRechargeReq req) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.rechargeMember(id, req));
    }

    @PutMapping("/members/{id}/level")
    @RequirePermission("member:level:discount:edit")
    public Result<MemberItemVo> updateMemberLevel(@PathVariable String id, @RequestBody MemberLevelAssignReq req) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.updateMemberLevel(id, req));
    }

    @PutMapping("/member-levels/{id}")
    @RequirePermission("member:level:discount:edit")
    public Result<MemberLevelVo> updateMemberLevelDef(@PathVariable String id,
                                                      @RequestBody MemberLevelUpdateReq req) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.updateMemberLevelDef(id, req));
    }

    // ---------------- 商品写接口 ----------------

    @PostMapping("/products")
    @RequirePermission("product:info:edit")
    public Result<ProductItemVo> createProduct(@RequestBody ProductSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.createProduct(req));
    }

    @PutMapping("/products/{id}")
    @RequirePermission("product:info:edit")
    public Result<ProductItemVo> updateProduct(@PathVariable String id, @RequestBody ProductSaveReq req) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.updateProduct(id, req));
    }

    @DeleteMapping("/products/{id}")
    @RequirePermission("product:info:edit")
    public Result<Void> deleteProduct(@PathVariable String id) {
        requireAdminPortal();
        adminMemberProductService.deleteProduct(id);
        return Result.ok();
    }

    @PatchMapping("/products/{id}/status")
    @RequirePermission("product:info:publish")
    public Result<ProductItemVo> updateProductStatus(@PathVariable String id, @RequestBody ProductStatusReq req) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.updateProductStatus(id, req));
    }

    @PutMapping("/products/{id}/stores")
    @RequirePermission("product:store:edit")
    public Result<List<ProductStoreVo>> updateProductStores(@PathVariable String id,
                                                            @RequestBody ProductStoresUpdateReq req) {
        requireAdminPortal();
        return Result.ok(adminMemberProductService.updateProductStores(id, req));
    }

    /** 门店端角色同样持有 member:info:view / product:info:view，管理后台只读接口仅允许 ADMIN 端访问 */
    private static void requireAdminPortal() {
        if (!"ADMIN".equals(AuthContext.require().getPortal())) {
            throw new BizException(ErrorCode.PORTAL_MISMATCH, "仅管理后台可访问");
        }
    }
}
