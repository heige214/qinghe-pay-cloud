package com.qinghe.paycloud.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.qinghe.paycloud.auth.AuthContext;
import com.qinghe.paycloud.common.AuditService;
import com.qinghe.paycloud.common.BizException;
import com.qinghe.paycloud.common.ErrorCode;
import com.qinghe.paycloud.common.TimeUtil;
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
import com.qinghe.paycloud.entity.Member;
import com.qinghe.paycloud.entity.MemberLevel;
import com.qinghe.paycloud.entity.MemberLog;
import com.qinghe.paycloud.entity.OrderItem;
import com.qinghe.paycloud.entity.Product;
import com.qinghe.paycloud.entity.ProductStore;
import com.qinghe.paycloud.entity.Store;
import com.qinghe.paycloud.entity.StoreOrder;
import com.qinghe.paycloud.entity.StoreStaff;
import com.qinghe.paycloud.mapper.MemberLevelMapper;
import com.qinghe.paycloud.mapper.MemberLogMapper;
import com.qinghe.paycloud.mapper.MemberMapper;
import com.qinghe.paycloud.mapper.OrderItemMapper;
import com.qinghe.paycloud.mapper.ProductMapper;
import com.qinghe.paycloud.mapper.ProductStoreMapper;
import com.qinghe.paycloud.mapper.StoreMapper;
import com.qinghe.paycloud.mapper.StoreOrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 管理后台 · 08 会员与商品（只读）。
 * 租户隔离由 TenantConfig 在 SQL 层自动注入 tenant_id；管理员 storeId 可空，不按门店写死。
 * 不改动门店端 MemberService / ProductService / StoreDtos，仅只读复用实体与 Mapper。
 */
@Service
public class AdminMemberProductService {

    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;

    private final MemberMapper memberMapper;
    private final MemberLevelMapper memberLevelMapper;
    private final MemberLogMapper memberLogMapper;
    private final StoreMapper storeMapper;
    private final StoreOrderMapper orderMapper;
    private final ProductMapper productMapper;
    private final ProductStoreMapper productStoreMapper;
    private final OrderItemMapper orderItemMapper;
    private final AuditService auditService;

    private static final long MAX_RECHARGE_AMOUNT = 100000L;
    private static final long DEFAULT_MEMBER_BALANCE = 0L;

    public AdminMemberProductService(MemberMapper memberMapper, MemberLevelMapper memberLevelMapper,
                                     MemberLogMapper memberLogMapper, StoreMapper storeMapper,
                                     StoreOrderMapper orderMapper, ProductMapper productMapper,
                                     ProductStoreMapper productStoreMapper, OrderItemMapper orderItemMapper,
                                     AuditService auditService) {
        this.memberMapper = memberMapper;
        this.memberLevelMapper = memberLevelMapper;
        this.memberLogMapper = memberLogMapper;
        this.storeMapper = storeMapper;
        this.orderMapper = orderMapper;
        this.productMapper = productMapper;
        this.productStoreMapper = productStoreMapper;
        this.orderItemMapper = orderItemMapper;
        this.auditService = auditService;
    }

    // ---------------- 会员 ----------------

    public PageVo<MemberItemVo> listMembers(String keyword, String levelId, Integer status,
                                            Integer page, Integer pageSize) {
        int p = normalizePage(page);
        int size = normalizePageSize(pageSize);
        if (status != null && status != 0 && status != 1) {
            throw new BizException(10001, "会员状态仅支持 0 或 1");
        }

        LambdaQueryWrapper<Member> wrapper = new LambdaQueryWrapper<>();
        String kw = trimToNull(keyword);
        if (kw != null) {
            wrapper.and(q -> q.like(Member::getName, kw)
                    .or().like(Member::getPhone, kw)
                    .or().like(Member::getMemberNo, kw));
        }
        String level = trimToNull(levelId);
        if (level != null) {
            String legacy = legacyLevelCode(level);
            if (legacy != null && !legacy.equals(level)) {
                wrapper.and(q -> q.eq(Member::getLevel, level).or().eq(Member::getLevel, legacy));
            } else {
                wrapper.eq(Member::getLevel, level);
            }
        }
        if (status != null) {
            wrapper.eq(Member::getStatus, status);
        }

        Long totalValue = memberMapper.selectCount(wrapper);
        long total = totalValue == null ? 0 : totalValue;

        wrapper.orderByDesc(Member::getCreatedAt).orderByAsc(Member::getId);
        wrapper.last("LIMIT " + size + " OFFSET " + ((long) (p - 1) * size));
        List<Member> rows = memberMapper.selectList(wrapper);

        Map<String, MemberLevel> levels = loadLevels(rows.stream().map(Member::getLevel).toList());
        Map<String, Store> stores = loadStores(rows.stream().map(Member::getStoreId).toList());

        List<MemberItemVo> list = rows.stream().map(m -> {
            MemberLevel lv = m.getLevel() == null ? null : levels.get(m.getLevel());
            Store store = m.getStoreId() == null ? null : stores.get(m.getStoreId());
            return new MemberItemVo(
                    m.getId(), m.getMemberNo(), m.getName(), m.getPhone(),
                    m.getLevel(), levelName(lv, m.getLevel()), discountRate(lv, m.getLevel()),
                    m.getStoreId(), store == null ? null : store.getName(),
                    m.getBalance() == null ? 0 : m.getBalance(),
                    m.getTotalConsumed() == null ? 0 : m.getTotalConsumed(),
                    m.getStatus() == null ? 0 : m.getStatus(),
                    TimeUtil.fmt(m.getCreatedAt())
            );
        }).toList();
        return new PageVo<>(list, total, p, size);
    }

    public List<MemberLevelVo> listMemberLevels() {
        List<MemberLevel> levels = memberLevelMapper.selectList(new LambdaQueryWrapper<MemberLevel>()
                .orderByDesc(MemberLevel::getDiscountRate)
                .orderByAsc(MemberLevel::getId));
        return levels.stream()
                .map(l -> new MemberLevelVo(l.getId(), l.getName(), l.getDiscountRate(), l.getUpgradeCondition()))
                .toList();
    }

    public List<WalletTransactionVo> walletTransactions(String memberId) {
        Member member = memberMapper.selectById(memberId);
        if (member == null) {
            throw new BizException(30004, "会员不存在");
        }
        List<MemberLog> logs = memberLogMapper.selectList(new LambdaQueryWrapper<MemberLog>()
                .eq(MemberLog::getMemberId, member.getId())
                .orderByDesc(MemberLog::getCreatedAt)
                .orderByDesc(MemberLog::getId));
        Map<String, String> orderNos = loadOrderNos(logs.stream().map(MemberLog::getOrderId).toList());
        return logs.stream().map(l -> new WalletTransactionVo(
                l.getId(),
                l.getType(),
                typeLabel(l.getType()),
                signedAmount(l.getType(), l.getAmount()),
                l.getBalanceAfter() == null ? 0 : l.getBalanceAfter(),
                l.getOrderId(),
                l.getOrderId() == null ? null : orderNos.get(l.getOrderId()),
                TimeUtil.fmt(l.getCreatedAt())
        )).toList();
    }

    // ---------------- 商品 ----------------

    public PageVo<ProductItemVo> listProducts(String keyword, String status, Integer page, Integer pageSize) {
        int p = normalizePage(page);
        int size = normalizePageSize(pageSize);

        String kw = trimToNull(keyword);
        String st = trimToNull(status);
        String upperStatus = null;
        if (st != null) {
            upperStatus = st.toUpperCase();
            if (!"ON".equals(upperStatus) && !"OFF".equals(upperStatus)) {
                throw new BizException(10001, "商品状态仅支持 ON / OFF");
            }
        }

        LambdaQueryWrapper<Product> countWrapper = new LambdaQueryWrapper<>();
        if (kw != null) {
            countWrapper.like(Product::getName, kw);
        }
        if (upperStatus != null) {
            countWrapper.eq(Product::getStatus, upperStatus);
        }
        Long totalValue = productMapper.selectCount(countWrapper);
        long total = totalValue == null ? 0 : totalValue;

        // 现有 Product 实体未映射 category 列；不改共享实体，显式列出列再 selectMaps（租户条件仍由拦截器注入）
        QueryWrapper<Product> listWrapper = new QueryWrapper<>();
        if (kw != null) {
            listWrapper.like("name", kw);
        }
        if (upperStatus != null) {
            listWrapper.eq("status", upperStatus);
        }
        listWrapper.select("id", "name", "category", "price", "color", "sort_no", "spec", "image_url", "status", "created_at")
                .orderByAsc("sort_no").orderByAsc("id")
                .last("LIMIT " + size + " OFFSET " + ((long) (p - 1) * size));
        List<Map<String, Object>> rows = productMapper.selectMaps(listWrapper);

        List<ProductItemVo> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            list.add(new ProductItemVo(
                    str(row.get("id")),
                    str(row.get("name")),
                    strOrEmpty(row.get("category")),
                    toLong(row.get("price")),
                    strOrEmpty(row.get("color")),
                    toInt(row.get("sort_no")),
                    strOrEmpty(row.get("spec")),
                    strOrEmpty(row.get("image_url")),
                    str(row.get("status")),
                    formatValue(row.get("created_at"))
            ));
        }
        return new PageVo<>(list, total, p, size);
    }

    public List<ProductStoreVo> productStores(String productId) {
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw new BizException(30005, "商品不存在");
        }
        List<ProductStore> links = productStoreMapper.selectList(new LambdaQueryWrapper<ProductStore>()
                .eq(ProductStore::getProductId, product.getId())
                .orderByAsc(ProductStore::getStoreId));
        Map<String, Store> stores = loadStores(links.stream().map(ProductStore::getStoreId).toList());
        return links.stream().map(link -> {
            Store store = stores.get(link.getStoreId());
            return new ProductStoreVo(
                    product.getId(),
                    link.getStoreId(),
                    store == null ? null : store.getCode(),
                    store == null ? null : store.getName(),
                    link.getStatus() == null ? 0 : link.getStatus()
            );
        }).toList();
    }

    // ---------------- 会员写接口 ----------------

    @Transactional
    public MemberItemVo createMember(MemberSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String name = required(req.name(), "会员姓名不能为空", 64);
        String phone = required(req.phone(), "手机号不能为空", 20);
        if (memberPhoneExists(phone, null)) {
            throw new BizException(ErrorCode.PHONE_EXISTS, "手机号已存在：" + phone);
        }
        String memberNo = emptyToNull(req.memberNo());
        if (memberNo == null) {
            memberNo = "M" + System.currentTimeMillis();
        } else if (memberNoExists(memberNo, null)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "会员号已存在：" + memberNo);
        }
        String levelId = validateLevelOptional(emptyToNull(req.levelId()));
        String storeId = validateStoreOptional(emptyToNull(req.storeId()));

        Member member = new Member();
        member.setId(TimeUtil.newId("m"));
        member.setTenantId(current.getTenantId());
        member.setMemberNo(memberNo);
        member.setStoreId(storeId);
        member.setName(name);
        member.setPhone(phone);
        member.setLevel(levelId);
        member.setBalance(DEFAULT_MEMBER_BALANCE);
        member.setTotalConsumed(0L);
        member.setStatus(1);
        member.setCreatedAt(LocalDateTime.now());
        memberMapper.insert(member);
        audit("MEMBER_CREATE", "member", member.getId(), detail(
                "memberNo", memberNo, "name", name, "phone", phone, "levelId", levelId, "storeId", storeId));
        return memberItem(member.getId());
    }

    @Transactional
    public MemberItemVo updateMember(String id, MemberSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        Member member = requireMember(id);
        String name = required(req.name(), "会员姓名不能为空", 64);
        String phone = required(req.phone(), "手机号不能为空", 20);
        if (!phone.equals(member.getPhone()) && memberPhoneExists(phone, id)) {
            throw new BizException(ErrorCode.PHONE_EXISTS, "手机号已存在：" + phone);
        }
        String memberNo = emptyToNull(req.memberNo());
        if (memberNo == null) {
            memberNo = member.getMemberNo();
        } else if (!memberNo.equals(member.getMemberNo()) && memberNoExists(memberNo, id)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "会员号已存在：" + memberNo);
        }
        String levelId = validateLevelOptional(emptyToNull(req.levelId()));
        String storeId = validateStoreOptional(emptyToNull(req.storeId()));
        UpdateWrapper<Member> wrapper = new UpdateWrapper<>();
        wrapper.eq("id", id)
                .set("name", name)
                .set("phone", phone)
                .set("member_no", memberNo)
                .set("level_id", levelId)
                .set("store_id", storeId);
        memberMapper.update(null, wrapper);
        audit("MEMBER_UPDATE", "member", id, detail(
                "memberNo", memberNo, "name", name, "phone", phone, "levelId", levelId, "storeId", storeId));
        return memberItem(id);
    }

    /** 软注销：仅允许余额为 0，置 status=0，不删除储值流水 */
    @Transactional
    public MemberItemVo deleteMember(String id) {
        Member member = requireMember(id);
        long balance = member.getBalance() == null ? 0L : member.getBalance();
        if (balance != 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "会员储值余额不为 0，无法注销");
        }
        memberMapper.update(null, new UpdateWrapper<Member>().eq("id", id).set("status", 0));
        audit("MEMBER_SOFT_DELETE", "member", id, detail(
                "memberNo", member.getMemberNo(), "name", member.getName(), "phone", member.getPhone()));
        return memberItem(id);
    }

    /** 储值充值：单笔 >0 且 <=100000 分，写 member_wallet_transactions，余额逐笔可重算 */
    @Transactional
    public MemberItemVo rechargeMember(String id, MemberRechargeReq req) {
        if (req == null || req.amount() == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "充值金额不能为空");
        }
        long amount = req.amount();
        if (amount <= 0 || amount > MAX_RECHARGE_AMOUNT) {
            throw new BizException(ErrorCode.BAD_REQUEST, "单笔充值金额必须大于 0 且不超过 100000 分（1000 元）");
        }
        StoreStaff current = AuthContext.require();
        Member member = memberMapper.selectOne(new LambdaQueryWrapper<Member>()
                .eq(Member::getId, id)
                .last("FOR UPDATE"));
        if (member == null) {
            throw new BizException(30004, "会员不存在");
        }
        if (member.getStatus() != null && member.getStatus() == 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "会员已注销，无法充值");
        }
        String idemKey = emptyToNull(req.idempotencyKey());
        if (idemKey != null) {
            if (idemKey.length() > 128) {
                throw new BizException(ErrorCode.BAD_REQUEST, "幂等键长度不能超过 128");
            }
            MemberLog existing = memberLogMapper.selectOne(new LambdaQueryWrapper<MemberLog>()
                    .eq(MemberLog::getIdempotencyKey, idemKey)
                    .last("LIMIT 1"));
            if (existing != null) {
                return memberItem(id);
            }
        }
        long balanceAfter = (member.getBalance() == null ? 0L : member.getBalance()) + amount;
        memberMapper.update(null, new UpdateWrapper<Member>().eq("id", id).set("balance", balanceAfter));

        MemberLog log = new MemberLog();
        log.setId(TimeUtil.newId("ml"));
        log.setTenantId(current.getTenantId());
        log.setStoreId(member.getStoreId());
        log.setMemberId(id);
        log.setType("RECHARGE");
        log.setAmount(amount);
        log.setBalanceAfter(balanceAfter);
        log.setOrderId(null);
        log.setOperatorId(current.getId());
        log.setIdempotencyKey(idemKey != null ? idemKey : "RECHARGE:" + log.getId());
        log.setCreatedAt(LocalDateTime.now());
        memberLogMapper.insert(log);
        audit("MEMBER_RECHARGE", "member", id, detail(
                "amount", amount, "balanceAfter", balanceAfter, "txId", log.getId()));
        return memberItem(id);
    }

    @Transactional
    public MemberItemVo updateMemberLevel(String id, MemberLevelAssignReq req) {
        if (req == null || emptyToNull(req.levelId()) == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "会员等级不能为空");
        }
        requireMember(id);
        String levelId = req.levelId().trim();
        if (!isValidLevel(levelId)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "会员等级不存在：" + levelId);
        }
        memberMapper.update(null, new UpdateWrapper<Member>().eq("id", id).set("level_id", levelId));
        audit("MEMBER_LEVEL_CHANGE", "member", id, detail("levelId", levelId));
        return memberItem(id);
    }

    @Transactional
    public MemberLevelVo updateMemberLevelDef(String id, MemberLevelUpdateReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        MemberLevel level = memberLevelMapper.selectById(id);
        if (level == null) {
            throw new BizException(30033, "会员等级不存在");
        }
        String name = required(req.name(), "等级名称不能为空", 64);
        Integer rate = req.discountRate();
        if (rate == null || rate < 1 || rate > 100) {
            throw new BizException(ErrorCode.BAD_REQUEST, "折扣率须为 1-100 的整数（95=95 折）");
        }
        Long sameName = memberLevelMapper.selectCount(new LambdaQueryWrapper<MemberLevel>()
                .eq(MemberLevel::getName, name)
                .ne(MemberLevel::getId, id));
        if (sameName != null && sameName > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "等级名称已存在：" + name);
        }
        String condition = emptyToNull(req.upgradeCondition());
        memberLevelMapper.update(null, new UpdateWrapper<MemberLevel>()
                .eq("id", id)
                .set("name", name)
                .set("discount_rate", rate)
                .set("upgrade_condition", condition));
        audit("MEMBER_LEVEL_UPDATE", "member_level", id, detail(
                "name", name, "discountRate", rate, "upgradeCondition", condition));
        return new MemberLevelVo(id, name, rate, condition);
    }

    // ---------------- 商品写接口 ----------------

    @Transactional
    public ProductItemVo createProduct(ProductSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        StoreStaff current = AuthContext.require();
        String name = required(req.name(), "商品名称不能为空", 64);
        long price = validatePrice(req.price());
        String status = normalizeProductStatus(req.status(), "ON");
        if (productNameExists(name, null)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "商品名称已存在：" + name);
        }
        String id = TimeUtil.newId("p");
        LocalDateTime now = LocalDateTime.now();
        Product product = new Product();
        product.setId(id);
        product.setTenantId(current.getTenantId());
        product.setName(name);
        product.setPrice(price);
        product.setColor(emptyToNull(req.color()));
        product.setSortNo(req.sortNo() == null ? 0 : req.sortNo());
        product.setSpec(emptyToNull(req.spec()));
        product.setImageUrl(emptyToNull(req.imageUrl()));
        product.setStatus(status);
        product.setCreatedAt(now);
        productMapper.insert(product);
        productMapper.update(null, new UpdateWrapper<Product>()
                .eq("id", id).set("category", emptyToNull(req.category())));

        // 新增时给营业中门店写 product_stores
        QueryWrapper<Store> openStoreQuery = new QueryWrapper<>();
        openStoreQuery.select("id").eq("status", "OPEN");
        List<Map<String, Object>> openStores = storeMapper.selectMaps(openStoreQuery);
        int linked = 0;
        for (Map<String, Object> row : openStores) {
            String storeId = str(row.get("id"));
            if (storeId == null) {
                continue;
            }
            ProductStore ps = new ProductStore();
            ps.setId(TimeUtil.newId("ps"));
            ps.setTenantId(current.getTenantId());
            ps.setProductId(id);
            ps.setStoreId(storeId);
            ps.setStatus(1);
            ps.setCreatedAt(now);
            productStoreMapper.insert(ps);
            linked++;
        }
        audit("PRODUCT_CREATE", "product", id, detail(
                "name", name, "category", emptyToNull(req.category()), "price", price,
                "status", status, "linkedStores", linked));
        return productItem(id);
    }

    @Transactional
    public ProductItemVo updateProduct(String id, ProductSaveReq req) {
        if (req == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        requireProduct(id);
        String name = required(req.name(), "商品名称不能为空", 64);
        long price = validatePrice(req.price());
        if (productNameExists(name, id)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "商品名称已存在：" + name);
        }
        int sortNo = req.sortNo() == null ? 0 : req.sortNo();
        productMapper.update(null, new UpdateWrapper<Product>()
                .eq("id", id)
                .set("name", name)
                .set("category", emptyToNull(req.category()))
                .set("price", price)
                .set("color", emptyToNull(req.color()))
                .set("sort_no", sortNo)
                .set("spec", emptyToNull(req.spec()))
                .set("image_url", emptyToNull(req.imageUrl())));
        audit("PRODUCT_UPDATE", "product", id, detail(
                "name", name, "category", emptyToNull(req.category()), "price", price));
        return productItem(id);
    }

    @Transactional
    public ProductItemVo updateProductStatus(String id, ProductStatusReq req) {
        requireProduct(id);
        String status = normalizeProductStatus(req == null ? null : req.status(), null);
        if (status == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "商品状态不能为空");
        }
        productMapper.update(null, new UpdateWrapper<Product>().eq("id", id).set("status", status));
        audit("PRODUCT_STATUS", "product", id, detail("status", status));
        return productItem(id);
    }

    @Transactional
    public void deleteProduct(String id) {
        Product product = requireProduct(id);
        Long refs = orderItemMapper.selectCount(new LambdaQueryWrapper<OrderItem>()
                .eq(OrderItem::getProductId, id));
        if (refs != null && refs > 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "商品已被订单明细引用，禁止删除，只能下架");
        }
        productStoreMapper.delete(new LambdaQueryWrapper<ProductStore>().eq(ProductStore::getProductId, id));
        productMapper.deleteById(id);
        audit("PRODUCT_DELETE", "product", id, detail(
                "name", product.getName(), "price", product.getPrice(), "status", product.getStatus()));
    }

    @Transactional
    public List<ProductStoreVo> updateProductStores(String id, ProductStoresUpdateReq req) {
        requireProduct(id);
        StoreStaff current = AuthContext.require();
        List<String> storeIds = req == null || req.storeIds() == null
                ? List.of()
                : req.storeIds().stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
        for (String storeId : storeIds) {
            Store store = storeMapper.selectById(storeId);
            if (store == null) {
                throw new BizException(30000, "门店不存在：" + storeId);
            }
        }
        productStoreMapper.delete(new LambdaQueryWrapper<ProductStore>().eq(ProductStore::getProductId, id));
        LocalDateTime now = LocalDateTime.now();
        for (String storeId : storeIds) {
            ProductStore ps = new ProductStore();
            ps.setId(TimeUtil.newId("ps"));
            ps.setTenantId(current.getTenantId());
            ps.setProductId(id);
            ps.setStoreId(storeId);
            ps.setStatus(1);
            ps.setCreatedAt(now);
            productStoreMapper.insert(ps);
        }
        audit("PRODUCT_STORES_UPDATE", "product", id, detail("storeIds", storeIds));
        return productStores(id);
    }

    // ---------------- 内部辅助 ----------------

    private Member requireMember(String id) {
        Member member = memberMapper.selectById(id);
        if (member == null) {
            throw new BizException(30004, "会员不存在");
        }
        return member;
    }

    private Product requireProduct(String id) {
        Product product = productMapper.selectById(id);
        if (product == null) {
            throw new BizException(30005, "商品不存在");
        }
        return product;
    }

    private MemberItemVo memberItem(String id) {
        Member m = requireMember(id);
        MemberLevel lv = m.getLevel() == null ? null : memberLevelMapper.selectById(m.getLevel());
        Store store = m.getStoreId() == null ? null : storeMapper.selectById(m.getStoreId());
        return new MemberItemVo(
                m.getId(), m.getMemberNo(), m.getName(), m.getPhone(),
                m.getLevel(), levelName(lv, m.getLevel()), discountRate(lv, m.getLevel()),
                m.getStoreId(), store == null ? null : store.getName(),
                m.getBalance() == null ? 0 : m.getBalance(),
                m.getTotalConsumed() == null ? 0 : m.getTotalConsumed(),
                m.getStatus() == null ? 0 : m.getStatus(),
                TimeUtil.fmt(m.getCreatedAt())
        );
    }

    private ProductItemVo productItem(String id) {
        QueryWrapper<Product> wrapper = new QueryWrapper<>();
        wrapper.select("id", "name", "category", "price", "color", "sort_no", "spec", "image_url", "status", "created_at")
                .eq("id", id)
                .last("LIMIT 1");
        List<Map<String, Object>> rows = productMapper.selectMaps(wrapper);
        if (rows == null || rows.isEmpty()) {
            throw new BizException(30005, "商品不存在");
        }
        Map<String, Object> row = rows.get(0);
        return new ProductItemVo(
                str(row.get("id")),
                str(row.get("name")),
                strOrEmpty(row.get("category")),
                toLong(row.get("price")),
                strOrEmpty(row.get("color")),
                toInt(row.get("sort_no")),
                strOrEmpty(row.get("spec")),
                strOrEmpty(row.get("image_url")),
                str(row.get("status")),
                formatValue(row.get("created_at"))
        );
    }

    private boolean memberPhoneExists(String phone, String excludeId) {
        LambdaQueryWrapper<Member> wrapper = new LambdaQueryWrapper<Member>().eq(Member::getPhone, phone);
        if (excludeId != null) {
            wrapper.ne(Member::getId, excludeId);
        }
        Long count = memberMapper.selectCount(wrapper);
        return count != null && count > 0;
    }

    private boolean memberNoExists(String memberNo, String excludeId) {
        LambdaQueryWrapper<Member> wrapper = new LambdaQueryWrapper<Member>().eq(Member::getMemberNo, memberNo);
        if (excludeId != null) {
            wrapper.ne(Member::getId, excludeId);
        }
        Long count = memberMapper.selectCount(wrapper);
        return count != null && count > 0;
    }

    private boolean productNameExists(String name, String excludeId) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<Product>().eq(Product::getName, name);
        if (excludeId != null) {
            wrapper.ne(Product::getId, excludeId);
        }
        Long count = productMapper.selectCount(wrapper);
        return count != null && count > 0;
    }

    /** 兼容 member_levels.id（ML_*）与旧等级编码（NORMAL/SILVER/GOLD） */
    private boolean isValidLevel(String levelId) {
        if (memberLevelMapper.selectById(levelId) != null) {
            return true;
        }
        String upper = levelId == null ? "" : levelId.trim().toUpperCase();
        return "NORMAL".equals(upper) || "SILVER".equals(upper) || "GOLD".equals(upper);
    }

    private String validateLevelOptional(String levelId) {
        if (levelId == null) {
            return null;
        }
        if (!isValidLevel(levelId)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "会员等级不存在：" + levelId);
        }
        return levelId;
    }

    private String validateStoreOptional(String storeId) {
        if (storeId == null) {
            return null;
        }
        Store store = storeMapper.selectById(storeId);
        if (store == null) {
            throw new BizException(30000, "门店不存在：" + storeId);
        }
        return storeId;
    }

    private static long validatePrice(Long price) {
        if (price == null || price < 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "商品售价必须为非负整数（单位分）");
        }
        return price;
    }

    private static String normalizeProductStatus(String value, String defaultValue) {
        String v = emptyToNull(value);
        if (v == null) {
            return defaultValue;
        }
        String upper = v.toUpperCase();
        if (!"ON".equals(upper) && !"OFF".equals(upper)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "商品状态仅支持 ON / OFF");
        }
        return upper;
    }

    private static String required(String value, String message, int maxLen) {
        String v = emptyToNull(value);
        if (v == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, message);
        }
        if (v.length() > maxLen) {
            throw new BizException(ErrorCode.BAD_REQUEST, message + "（长度不能超过 " + maxLen + "）");
        }
        return v;
    }

    private static String emptyToNull(String value) {
        return trimToNull(value);
    }

    private void audit(String action, String targetType, String targetId, Map<String, Object> detail) {
        auditService.record(action, targetType, targetId, detail);
    }

    private static Map<String, Object> detail(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }

    private Map<String, MemberLevel> loadLevels(Collection<String> ids) {
        List<String> distinct = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        List<MemberLevel> levels = memberLevelMapper.selectList(new LambdaQueryWrapper<MemberLevel>()
                .in(MemberLevel::getId, distinct));
        Map<String, MemberLevel> map = new HashMap<>();
        for (MemberLevel l : levels) {
            map.put(l.getId(), l);
        }
        return map;
    }

    private Map<String, Store> loadStores(Collection<String> ids) {
        List<String> distinct = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        List<Store> stores = storeMapper.selectList(new LambdaQueryWrapper<Store>().in(Store::getId, distinct));
        Map<String, Store> map = new HashMap<>();
        for (Store s : stores) {
            map.put(s.getId(), s);
        }
        return map;
    }

    private Map<String, String> loadOrderNos(Collection<String> orderIds) {
        List<String> distinct = orderIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            return Map.of();
        }
        List<StoreOrder> orders = orderMapper.selectList(new LambdaQueryWrapper<StoreOrder>()
                .in(StoreOrder::getId, distinct));
        Map<String, String> map = new HashMap<>();
        for (StoreOrder o : orders) {
            map.put(o.getId(), o.getOrderNo());
        }
        return map;
    }

    /** 兼容门店端旧等级编码（NORMAL / SILVER / GOLD）与 member_levels.id（ML_*） */
    private static String levelName(MemberLevel level, String levelId) {
        if (level != null && level.getName() != null) {
            return level.getName();
        }
        String legacy = legacyLevelCode(levelId);
        if (legacy == null) {
            return levelId == null ? null : levelId;
        }
        return switch (legacy) {
            case "GOLD" -> "金卡";
            case "SILVER" -> "银卡";
            default -> "普通";
        };
    }

    private static Integer discountRate(MemberLevel level, String levelId) {
        if (level != null && level.getDiscountRate() != null) {
            return level.getDiscountRate();
        }
        String legacy = legacyLevelCode(levelId);
        if (legacy == null) {
            return null;
        }
        return switch (legacy) {
            case "GOLD" -> 90;
            case "SILVER" -> 95;
            default -> 100;
        };
    }

    private static String legacyLevelCode(String levelId) {
        if (levelId == null) {
            return null;
        }
        String key = levelId.trim().toUpperCase();
        if (key.isEmpty()) {
            return null;
        }
        if (key.contains("GOLD")) {
            return "GOLD";
        }
        if (key.contains("SILVER")) {
            return "SILVER";
        }
        if (key.contains("NORMAL")) {
            return "NORMAL";
        }
        return null;
    }

    /** 储值流水统一带符号：消费为负、充值/退款冲正为正（兼容库内两种记法） */
    private static long signedAmount(String type, Long amount) {
        long raw = amount == null ? 0 : amount;
        if (type == null) {
            return raw;
        }
        return switch (type) {
            case "CONSUME" -> -Math.abs(raw);
            case "RECHARGE", "REFUND_REVERSE" -> Math.abs(raw);
            default -> raw;
        };
    }

    private static String typeLabel(String type) {
        if (type == null) {
            return "";
        }
        return switch (type) {
            case "RECHARGE" -> "充值";
            case "CONSUME" -> "消费";
            case "REFUND_REVERSE" -> "退款冲正";
            default -> type;
        };
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static String strOrEmpty(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static long toLong(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        return value == null ? 0 : Long.parseLong(String.valueOf(value));
    }

    private static int toInt(Object value) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        return value == null ? 0 : Integer.parseInt(String.valueOf(value));
    }

    private static String formatValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.time.LocalDateTime ldt) {
            return TimeUtil.fmt(ldt);
        }
        if (value instanceof java.sql.Timestamp ts) {
            return TimeUtil.fmt(ts.toLocalDateTime());
        }
        return String.valueOf(value);
    }

    private static int normalizePage(Integer page) {
        return page == null || page < 1 ? 1 : page;
    }

    private static int normalizePageSize(Integer pageSize) {
        if (pageSize == null || pageSize < 1) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(pageSize, MAX_PAGE_SIZE);
    }
}
