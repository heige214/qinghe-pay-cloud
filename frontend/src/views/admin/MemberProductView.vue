<template>
  <div class="member-product">
    <div class="page-head">
      <div>
        <h2>会员与商品</h2>
        <p>青禾支付云 · 管理后台会员与商品管理</p>
      </div>
      <div class="head-actions">
        <template v-if="activeTab === 'member' && canMember">
          <button v-if="canLevelEdit" type="button" class="btn" @click="openLevelSettings">
            等级设置
          </button>
          <button v-if="canMemberEdit" type="button" class="btn primary" @click="openMemberCreate">
            新增会员
          </button>
        </template>
        <button
          v-if="activeTab === 'product' && canProduct && canProductEdit"
          type="button"
          class="btn primary"
          @click="openProductCreate"
        >
          新增商品
        </button>
      </div>
    </div>

    <div v-if="!canMember && !canProduct" class="state-card paper-card">
      <strong>暂无访问权限</strong>
      <p>当前账号没有会员或商品的查看权限。</p>
    </div>

    <template v-else>
      <div class="tabs paper-card">
        <button
          v-if="canMember"
          type="button"
          class="tab-btn"
          :class="{ active: activeTab === 'member' }"
          @click="switchTab('member')"
        >
          会员
        </button>
        <button
          v-if="canProduct"
          type="button"
          class="tab-btn"
          :class="{ active: activeTab === 'product' }"
          @click="switchTab('product')"
        >
          商品
        </button>
      </div>

      <!-- ============ 会员 ============ -->
      <section v-if="activeTab === 'member' && canMember" class="tab-panel">
        <div class="filters paper-card">
          <label class="field grow">
            <span>关键词</span>
            <input
              v-model="memberFilters.keyword"
              class="input"
              placeholder="姓名 / 手机号 / 会员号"
              @keyup.enter="applyMemberFilters"
            />
          </label>
          <label v-if="canLevels" class="field">
            <span>会员等级</span>
            <select v-model="memberFilters.levelId" class="input" @change="applyMemberFilters">
              <option value="">全部等级</option>
              <option v-for="lv in levels" :key="lv.id" :value="lv.id">
                {{ lv.name }}{{ lv.discountRate != null ? `（折扣率 ${lv.discountRate}%）` : '' }}
              </option>
            </select>
          </label>
          <label class="field">
            <span>状态</span>
            <select v-model="memberFilters.status" class="input" @change="applyMemberFilters">
              <option value="">全部状态</option>
              <option value="1">正常</option>
              <option value="0">停用</option>
            </select>
          </label>
          <div class="filter-actions">
            <button type="button" class="btn primary" @click="applyMemberFilters">查询</button>
            <button type="button" class="btn" @click="resetMemberFilters">重置</button>
          </div>
        </div>

        <!-- 会员详情 -->
        <div v-if="selectedMember" class="detail-panel paper-card">
          <div class="detail-head">
            <div>
              <strong>{{ selectedMember.name }}</strong>
              <span class="detail-sub">{{ selectedMember.memberNo }} · {{ selectedMember.phone }}</span>
            </div>
            <div class="detail-head-actions">
              <button
                v-if="canRecharge"
                type="button"
                class="btn sm primary"
                @click="openRecharge(selectedMember)"
              >
                充值
              </button>
              <button
                v-if="canLevelEdit"
                type="button"
                class="btn sm"
                @click="openLevelAssign(selectedMember)"
              >
                改等级
              </button>
              <button v-if="canMemberEdit" type="button" class="btn sm" @click="openMemberEdit(selectedMember)">
                编辑
              </button>
              <button
                v-if="canMemberEdit"
                type="button"
                class="btn sm danger"
                @click="handleDeleteMember(selectedMember)"
              >
                注销
              </button>
              <button type="button" class="link-btn" @click="closeMemberDetail">收起</button>
            </div>
          </div>
          <dl class="detail-grid">
            <div>
              <dt>会员等级</dt>
              <dd>
                {{ selectedMember.levelName || '—' }}
                <small v-if="selectedMember.discountRate != null">折扣率 {{ selectedMember.discountRate }}%</small>
              </dd>
            </div>
            <div>
              <dt>归属门店</dt>
              <dd>{{ selectedMember.storeName || '—' }}</dd>
            </div>
            <div>
              <dt>储值余额</dt>
              <dd class="num em">{{ fenToYuan(selectedMember.balance) }}</dd>
            </div>
            <div>
              <dt>累计消费</dt>
              <dd class="num">{{ fenToYuan(selectedMember.totalConsumed) }}</dd>
            </div>
            <div>
              <dt>状态</dt>
              <dd>{{ selectedMember.status === 1 ? '正常' : '停用' }}</dd>
            </div>
            <div>
              <dt>入会时间</dt>
              <dd>{{ selectedMember.createdAt || '—' }}</dd>
            </div>
          </dl>

          <div v-if="canWallet" class="wallet-block">
            <div class="wallet-head">
              <span>储值流水</span>
              <button
                type="button"
                class="btn sm"
                :disabled="walletLoading"
                @click="loadWallet(selectedMember.id)"
              >
                {{ walletLoading ? '加载中…' : walletLoaded ? '刷新流水' : '查看储值流水' }}
              </button>
            </div>
            <div v-if="walletError" class="inline-error">
              <span>{{ walletError }}</span>
              <button type="button" class="link-btn" @click="loadWallet(selectedMember.id)">重试</button>
            </div>
            <div v-else-if="walletLoading" class="inline-loading">
              <span class="spinner small" />
              <span>正在加载储值流水…</span>
            </div>
            <div v-else-if="walletLoaded && !walletList.length" class="inline-empty">该会员暂无储值流水</div>
            <div v-else-if="walletLoaded" class="table-wrap">
              <table class="table">
                <thead>
                  <tr>
                    <th>时间</th>
                    <th>类型</th>
                    <th class="right">变动金额</th>
                    <th class="right">变动后余额</th>
                    <th>关联订单号</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="tx in walletList" :key="tx.id">
                    <td class="muted">{{ tx.createdAt || '—' }}</td>
                    <td>{{ tx.typeLabel || tx.type }}</td>
                    <td class="right num strong" :class="tx.amount < 0 ? 'out' : 'in'">
                      {{ signedFen(tx.amount) }}
                    </td>
                    <td class="right num">{{ fenToYuan(tx.balanceAfter) }}</td>
                    <td class="mono">{{ tx.orderNo || '—' }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </div>

        <div class="paper-card panel">
          <div v-if="memberLoading" class="state-card">
            <span class="spinner" />
            <span>正在加载会员列表…</span>
          </div>
          <div v-else-if="memberError" class="state-card error">
            <strong>会员列表加载失败</strong>
            <p>{{ memberError }}</p>
            <button type="button" class="btn primary" @click="loadMembers">重试</button>
          </div>
          <div v-else-if="!members.length" class="state-card">
            <strong>暂无会员</strong>
            <p>没有符合筛选条件的会员记录。</p>
          </div>
          <template v-else>
            <div class="table-wrap">
              <table class="table">
                <thead>
                  <tr>
                    <th>会员号</th>
                    <th>姓名</th>
                    <th>手机号</th>
                    <th>等级</th>
                    <th>归属门店</th>
                    <th class="right">储值余额</th>
                    <th>状态</th>
                    <th>操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr
                    v-for="m in members"
                    :key="m.id"
                    :class="{ selected: selectedMember?.id === m.id }"
                  >
                    <td class="mono">{{ m.memberNo }}</td>
                    <td class="strong">{{ m.name }}</td>
                    <td class="num">{{ m.phone }}</td>
                    <td>{{ m.levelName || '—' }}</td>
                    <td>{{ m.storeName || '—' }}</td>
                    <td class="right num em">{{ fenToYuan(m.balance) }}</td>
                    <td>
                      <span class="tag" :class="m.status === 1 ? 'success' : 'muted'">
                        {{ m.status === 1 ? '正常' : '停用' }}
                      </span>
                    </td>
                    <td>
                      <div class="row-actions">
                        <button type="button" class="btn sm" @click="openMemberDetail(m, false)">详情</button>
                        <button
                          v-if="canWallet"
                          type="button"
                          class="btn sm primary"
                          @click="openMemberDetail(m, true)"
                        >
                          储值流水
                        </button>
                        <button v-if="canRecharge" type="button" class="btn sm" @click="openRecharge(m)">
                          充值
                        </button>
                        <button v-if="canLevelEdit" type="button" class="btn sm" @click="openLevelAssign(m)">
                          改等级
                        </button>
                        <button v-if="canMemberEdit" type="button" class="btn sm" @click="openMemberEdit(m)">
                          编辑
                        </button>
                        <button
                          v-if="canMemberEdit"
                          type="button"
                          class="btn sm danger"
                          @click="handleDeleteMember(m)"
                        >
                          注销
                        </button>
                      </div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div class="pager">
              <span>共 {{ memberTotal }} 条 · 第 {{ memberPage }} / {{ memberTotalPages }} 页</span>
              <div class="pager-btns">
                <button
                  type="button"
                  class="btn sm"
                  :disabled="memberPage <= 1 || memberLoading"
                  @click="goMemberPage(memberPage - 1)"
                >
                  上一页
                </button>
                <button
                  type="button"
                  class="btn sm"
                  :disabled="memberPage >= memberTotalPages || memberLoading"
                  @click="goMemberPage(memberPage + 1)"
                >
                  下一页
                </button>
              </div>
            </div>
          </template>
        </div>
      </section>

      <!-- ============ 商品 ============ -->
      <section v-if="activeTab === 'product' && canProduct" class="tab-panel">
        <div class="filters paper-card">
          <label class="field grow">
            <span>关键词</span>
            <input
              v-model="productFilters.keyword"
              class="input"
              placeholder="商品名称"
              @keyup.enter="applyProductFilters"
            />
          </label>
          <label class="field">
            <span>上下架</span>
            <select v-model="productFilters.status" class="input" @change="applyProductFilters">
              <option value="">全部</option>
              <option value="ON">上架</option>
              <option value="OFF">下架</option>
            </select>
          </label>
          <div class="filter-actions">
            <button type="button" class="btn primary" @click="applyProductFilters">查询</button>
            <button type="button" class="btn" @click="resetProductFilters">重置</button>
          </div>
        </div>

        <!-- 适用门店 -->
        <div v-if="selectedProduct" class="detail-panel paper-card">
          <div class="detail-head">
            <div>
              <strong>「{{ selectedProduct.name }}」适用门店</strong>
              <span class="detail-sub">商品编号 {{ selectedProduct.id }}</span>
            </div>
            <div class="detail-head-actions">
              <button
                v-if="canProductStoreEdit && selectedProduct"
                type="button"
                class="btn sm"
                @click="openProductStoresEdit(selectedProduct)"
              >
                调整适用门店
              </button>
              <button type="button" class="link-btn" @click="selectedProduct = null">收起</button>
            </div>
          </div>
          <div v-if="storesLoading" class="inline-loading">
            <span class="spinner small" />
            <span>正在加载适用门店…</span>
          </div>
          <div v-else-if="storesError" class="inline-error">
            <span>{{ storesError }}</span>
            <button type="button" class="link-btn" @click="openProductStores(selectedProduct, true)">重试</button>
          </div>
          <div v-else-if="!storesList.length" class="inline-empty">该商品暂无适用门店</div>
          <div v-else class="store-chips">
            <span v-for="s in storesList" :key="s.storeId" class="store-chip" :class="{ off: s.status !== 1 }">
              {{ s.storeName || s.storeId }}
              <small>{{ s.storeCode || s.storeId }} · {{ s.status === 1 ? '适用' : '停用' }}</small>
            </span>
          </div>
        </div>

        <div class="paper-card panel">
          <div v-if="productLoading" class="state-card">
            <span class="spinner" />
            <span>正在加载商品列表…</span>
          </div>
          <div v-else-if="productError" class="state-card error">
            <strong>商品列表加载失败</strong>
            <p>{{ productError }}</p>
            <button type="button" class="btn primary" @click="loadProducts">重试</button>
          </div>
          <div v-else-if="!products.length" class="state-card">
            <strong>暂无商品</strong>
            <p>没有符合筛选条件的商品记录。</p>
          </div>
          <template v-else>
            <div class="table-wrap">
              <table class="table">
                <thead>
                  <tr>
                    <th>商品名称</th>
                    <th>分类</th>
                    <th>规格</th>
                    <th class="right">售价</th>
                    <th class="right">排序</th>
                    <th>状态</th>
                    <th>创建时间</th>
                    <th v-if="canProductStores || canProductStoreEdit || canProductEdit || canPublish">操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="p in products" :key="p.id" :class="{ selected: selectedProduct?.id === p.id }">
                    <td>
                      <span class="color-dot" :style="{ background: p.color || '#cfe0c3' }" />
                      <span class="strong">{{ p.name }}</span>
                    </td>
                    <td>{{ p.category || '—' }}</td>
                    <td>{{ p.spec || '—' }}</td>
                    <td class="right num em">{{ fenToYuan(p.price) }}</td>
                    <td class="right num">{{ p.sortNo }}</td>
                    <td>
                      <span class="tag" :class="p.status === 'ON' ? 'success' : 'muted'">
                        {{ p.status === 'ON' ? '上架' : '下架' }}
                      </span>
                    </td>
                    <td class="muted">{{ p.createdAt || '—' }}</td>
                    <td v-if="canProductStores || canProductStoreEdit || canProductEdit || canPublish">
                      <div class="row-actions">
                        <button
                          v-if="canProductStores"
                          type="button"
                          class="btn sm"
                          @click="openProductStores(p)"
                        >
                          {{ selectedProduct?.id === p.id ? '收起门店' : '适用门店' }}
                        </button>
                        <button
                          v-if="canProductStoreEdit"
                          type="button"
                          class="btn sm"
                          @click="openProductStoresEdit(p)"
                        >
                          调整门店
                        </button>
                        <button v-if="canProductEdit" type="button" class="btn sm" @click="openProductEdit(p)">
                          编辑
                        </button>
                        <button v-if="canPublish" type="button" class="btn sm" @click="toggleProductStatus(p)">
                          {{ p.status === 'ON' ? '下架' : '上架' }}
                        </button>
                        <button
                          v-if="canProductEdit"
                          type="button"
                          class="btn sm danger"
                          @click="handleDeleteProduct(p)"
                        >
                          删除
                        </button>
                      </div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div class="pager">
              <span>共 {{ productTotal }} 条 · 第 {{ productPage }} / {{ productTotalPages }} 页</span>
              <div class="pager-btns">
                <button
                  type="button"
                  class="btn sm"
                  :disabled="productPage <= 1 || productLoading"
                  @click="goProductPage(productPage - 1)"
                >
                  上一页
                </button>
                <button
                  type="button"
                  class="btn sm"
                  :disabled="productPage >= productTotalPages || productLoading"
                  @click="goProductPage(productPage + 1)"
                >
                  下一页
                </button>
              </div>
            </div>
          </template>
        </div>
      </section>
    </template>

    <!-- 会员新增 / 编辑弹窗 -->
    <div v-if="memberModalOpen" class="modal-mask" @click.self="memberModalOpen = false">
      <div class="modal paper-card">
        <div class="modal-head">
          <strong>{{ memberModalMode === 'create' ? '新增会员' : '编辑会员' }}</strong>
          <button type="button" class="link-btn" @click="memberModalOpen = false">关闭</button>
        </div>
        <p v-if="memberModalError" class="modal-error">{{ memberModalError }}</p>
        <div class="form-grid">
          <label>姓名<input v-model="memberForm.name" placeholder="会员姓名" /></label>
          <label>手机号<input v-model="memberForm.phone" placeholder="手机号" /></label>
          <label>会员号<input v-model="memberForm.memberNo" placeholder="留空自动生成" /></label>
          <label v-if="levels.length || memberLegacyLevelLabel">
            会员等级
            <select v-model="memberForm.levelId">
              <option value="">不设置等级</option>
              <option
                v-if="
                  memberLegacyLevelLabel &&
                  memberForm.levelId &&
                  !levels.some((l) => l.id === memberForm.levelId)
                "
                :value="memberForm.levelId"
              >
                {{ memberLegacyLevelLabel }}
              </option>
              <option v-for="lv in levels" :key="lv.id" :value="lv.id">
                {{ lv.name }}{{ lv.discountRate != null ? `（${lv.discountRate}%）` : '' }}
              </option>
            </select>
          </label>
          <label class="span-2">
            归属门店
            <select v-model="memberForm.storeId">
              <option value="">不归属门店</option>
              <option v-for="s in storeOptions" :key="s.id" :value="s.id">
                {{ s.name }}（{{ s.code }}）
              </option>
            </select>
          </label>
        </div>
        <div class="modal-actions">
          <button type="button" class="btn" @click="memberModalOpen = false">取消</button>
          <button type="button" class="btn primary" :disabled="modalSaving" @click="submitMemberForm">
            {{ modalSaving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 储值充值弹窗 -->
    <div v-if="rechargeModalOpen && rechargeTarget" class="modal-mask" @click.self="rechargeModalOpen = false">
      <div class="modal paper-card">
        <div class="modal-head">
          <strong>会员储值充值</strong>
          <button type="button" class="link-btn" @click="rechargeModalOpen = false">关闭</button>
        </div>
        <p class="modal-hint">
          {{ rechargeTarget.name }}（{{ rechargeTarget.phone }}） · 当前余额
          {{ fenToYuan(rechargeTarget.balance) }} · 单笔充值 &gt; 0 且 ≤ 1000 元，充值后写入储值流水。
        </p>
        <p v-if="rechargeError" class="modal-error">{{ rechargeError }}</p>
        <div class="form-grid">
          <label class="span-2">
            充值金额（元）
            <input v-model="rechargeYuan" type="number" min="0.01" max="1000" step="0.01" placeholder="如 100.00" />
          </label>
        </div>
        <div class="modal-actions">
          <button type="button" class="btn" @click="rechargeModalOpen = false">取消</button>
          <button type="button" class="btn primary" :disabled="modalSaving" @click="submitRecharge">
            {{ modalSaving ? '充值中…' : '确认充值' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 会员等级调整弹窗 -->
    <div v-if="levelAssignOpen && levelAssignTarget" class="modal-mask" @click.self="levelAssignOpen = false">
      <div class="modal paper-card">
        <div class="modal-head">
          <strong>调整会员等级</strong>
          <button type="button" class="link-btn" @click="levelAssignOpen = false">关闭</button>
        </div>
        <p class="modal-hint">
          {{ levelAssignTarget.name }}（{{ levelAssignTarget.memberNo }}） · 当前等级
          {{ levelAssignTarget.levelName || '—' }}
        </p>
        <p v-if="levelAssignError" class="modal-error">{{ levelAssignError }}</p>
        <div class="form-grid">
          <label class="span-2">
            目标等级
            <select v-model="levelAssignValue">
              <option value="">请选择等级</option>
              <option v-for="lv in levels" :key="lv.id" :value="lv.id">
                {{ lv.name }}{{ lv.discountRate != null ? `（折扣率 ${lv.discountRate}%）` : '' }}
              </option>
            </select>
          </label>
        </div>
        <div class="modal-actions">
          <button type="button" class="btn" @click="levelAssignOpen = false">取消</button>
          <button type="button" class="btn primary" :disabled="modalSaving" @click="submitLevelAssign">
            {{ modalSaving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 会员等级定义设置弹窗 -->
    <div v-if="levelSettingsOpen" class="modal-mask" @click.self="levelSettingsOpen = false">
      <div class="modal paper-card">
        <div class="modal-head">
          <strong>会员等级设置</strong>
          <button type="button" class="link-btn" @click="levelSettingsOpen = false">关闭</button>
        </div>
        <p class="modal-hint">编辑等级名称、折扣率（1-100，95=95 折）与升级条件，保存后写入操作日志。</p>
        <p v-if="levelSettingsError" class="modal-error">{{ levelSettingsError }}</p>
        <div class="form-grid">
          <label class="span-2">
            选择等级
            <select v-model="levelSettingsId" @change="onLevelSettingsSelect">
              <option value="">请选择等级</option>
              <option v-for="lv in levels" :key="lv.id" :value="lv.id">{{ lv.name }}</option>
            </select>
          </label>
          <label>等级名称<input v-model="levelSettingsForm.name" placeholder="如 金卡" /></label>
          <label>
            折扣率（%）
            <input v-model="levelSettingsForm.discountRate" type="number" min="1" max="100" step="1" />
          </label>
          <label class="span-2">
            升级条件
            <input v-model="levelSettingsForm.upgradeCondition" placeholder="如 累计消费满 2000 元" />
          </label>
        </div>
        <div class="modal-actions">
          <button type="button" class="btn" @click="levelSettingsOpen = false">取消</button>
          <button type="button" class="btn primary" :disabled="modalSaving" @click="submitLevelSettings">
            {{ modalSaving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 商品新增 / 编辑弹窗 -->
    <div v-if="productModalOpen" class="modal-mask" @click.self="productModalOpen = false">
      <div class="modal paper-card">
        <div class="modal-head">
          <strong>{{ productModalMode === 'create' ? '新增商品' : '编辑商品' }}</strong>
          <button type="button" class="link-btn" @click="productModalOpen = false">关闭</button>
        </div>
        <p class="modal-hint">售价按元输入，提交时换算为分；新增商品会自动关联当前营业中的门店。</p>
        <p v-if="productModalError" class="modal-error">{{ productModalError }}</p>
        <div class="form-grid">
          <label>商品名称<input v-model="productForm.name" placeholder="如 茉莉奶绿" /></label>
          <label>分类<input v-model="productForm.category" placeholder="如 茶饮" /></label>
          <label>
            售价（元）
            <input v-model="productForm.priceYuan" type="number" min="0" step="0.01" placeholder="如 18.00" />
          </label>
          <label>排序号<input v-model.number="productForm.sortNo" type="number" step="1" /></label>
          <label>规格<input v-model="productForm.spec" placeholder="如 500ml" /></label>
          <label>色块<input v-model="productForm.color" placeholder="#cfe0c3" /></label>
          <label class="span-2">图片地址<input v-model="productForm.imageUrl" placeholder="可选" /></label>
          <label v-if="productModalMode === 'create'">
            上架状态
            <select v-model="productForm.status">
              <option value="ON">上架</option>
              <option value="OFF">下架</option>
            </select>
          </label>
        </div>
        <div class="modal-actions">
          <button type="button" class="btn" @click="productModalOpen = false">取消</button>
          <button type="button" class="btn primary" :disabled="modalSaving" @click="submitProductForm">
            {{ modalSaving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 商品适用门店调整弹窗 -->
    <div
      v-if="productStoresModalOpen && productStoresTarget"
      class="modal-mask"
      @click.self="productStoresModalOpen = false"
    >
      <div class="modal paper-card">
        <div class="modal-head">
          <strong>调整「{{ productStoresTarget.name }}」适用门店</strong>
          <button type="button" class="link-btn" @click="productStoresModalOpen = false">关闭</button>
        </div>
        <p v-if="productStoresError" class="modal-error">{{ productStoresError }}</p>
        <div v-if="productStoresLoading" class="inline-loading">
          <span class="spinner small" />
          <span>正在加载适用门店…</span>
        </div>
        <div v-else class="check-grid">
          <label v-for="s in storeOptions" :key="s.id" class="check-item">
            <input v-model="productStoresSelected" type="checkbox" :value="s.id" />
            <span>{{ s.name }}（{{ s.code }}）</span>
          </label>
          <div v-if="!storeOptions.length" class="inline-empty">暂无可选门店</div>
        </div>
        <div class="modal-actions">
          <button type="button" class="btn" @click="productStoresModalOpen = false">取消</button>
          <button
            type="button"
            class="btn primary"
            :disabled="modalSaving || productStoresLoading"
            @click="submitProductStoresEdit"
          >
            {{ modalSaving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { ApiError } from '@/api/http'
import { can } from '@/api/auth'
import {
  createAdminMember,
  createAdminProduct,
  deleteAdminMember,
  deleteAdminProduct,
  fetchAdminMemberLevels,
  fetchAdminMemberWalletTransactions,
  fetchAdminMembers,
  fetchAdminProductStores,
  fetchAdminProducts,
  fetchAdminStoreOptions,
  rechargeAdminMember,
  updateAdminMember,
  updateAdminMemberLevel,
  updateAdminMemberLevelDef,
  updateAdminProduct,
  updateAdminProductStatus,
  updateAdminProductStores,
  type AdminMemberItem,
  type AdminMemberLevel,
  type AdminMemberPayload,
  type AdminProductItem,
  type AdminProductPayload,
  type AdminProductStore,
  type AdminStoreOption,
  type AdminWalletTransaction,
} from '@/api/adminMemberProduct'

type TabKey = 'member' | 'product'

const PAGE_SIZE = 10

const canMember = computed(() => can('member:info:view'))
const canProduct = computed(() => can('product:info:view'))
const canLevels = computed(() => can('member:level:view'))
const canWallet = computed(() => can('member:record:view'))
const canProductStores = computed(() => can('product:store:view'))
const canMemberEdit = computed(() => can('member:info:edit'))
const canRecharge = computed(() => can('member:balance:recharge'))
const canLevelEdit = computed(() => can('member:level:discount:edit'))
const canProductEdit = computed(() => can('product:info:edit'))
const canPublish = computed(() => can('product:info:publish'))
const canProductStoreEdit = computed(() => can('product:store:edit'))

const activeTab = ref<TabKey>('member')

function errorText(e: unknown, fallback: string): string {
  return e instanceof ApiError ? e.message : fallback
}

function fenToYuan(fen: number): string {
  const sign = fen < 0 ? '-' : ''
  return `${sign}¥${(Math.abs(fen) / 100).toLocaleString('zh-CN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`
}

function signedFen(fen: number): string {
  return fen > 0 ? `+${fenToYuan(fen)}` : fenToYuan(fen)
}

// ---------------- 会员列表 ----------------
const memberFilters = reactive({ keyword: '', levelId: '', status: '' })
const memberPage = ref(1)
const memberTotal = ref(0)
const members = ref<AdminMemberItem[]>([])
const memberLoading = ref(false)
const memberError = ref('')
const memberTotalPages = computed(() => Math.max(1, Math.ceil(memberTotal.value / PAGE_SIZE)))

const levels = ref<AdminMemberLevel[]>([])

async function loadLevels() {
  if (!canLevels.value) return
  try {
    levels.value = await fetchAdminMemberLevels()
  } catch {
    levels.value = []
  }
}

async function loadMembers() {
  if (!canMember.value) return
  memberLoading.value = true
  memberError.value = ''
  try {
    const res = await fetchAdminMembers({
      keyword: memberFilters.keyword,
      levelId: memberFilters.levelId,
      status: memberFilters.status === '' ? undefined : Number(memberFilters.status),
      page: memberPage.value,
      pageSize: PAGE_SIZE,
    })
    members.value = res.list ?? []
    memberTotal.value = res.total ?? 0
  } catch (e) {
    members.value = []
    memberTotal.value = 0
    memberError.value = errorText(e, '加载失败，请稍后重试')
  } finally {
    memberLoading.value = false
  }
}

function applyMemberFilters() {
  memberPage.value = 1
  selectedMember.value = null
  walletLoaded.value = false
  walletList.value = []
  walletError.value = ''
  loadMembers()
}

function resetMemberFilters() {
  memberFilters.keyword = ''
  memberFilters.levelId = ''
  memberFilters.status = ''
  applyMemberFilters()
}

function goMemberPage(page: number) {
  if (page < 1 || page > memberTotalPages.value || page === memberPage.value) return
  memberPage.value = page
  loadMembers()
}

// ---------------- 会员详情 + 储值流水 ----------------
const selectedMember = ref<AdminMemberItem | null>(null)
const walletList = ref<AdminWalletTransaction[]>([])
const walletLoading = ref(false)
const walletError = ref('')
const walletLoaded = ref(false)

function closeMemberDetail() {
  selectedMember.value = null
  walletList.value = []
  walletError.value = ''
  walletLoaded.value = false
}

async function openMemberDetail(member: AdminMemberItem, withWallet: boolean) {
  if (selectedMember.value?.id === member.id && !withWallet) {
    closeMemberDetail()
    return
  }
  const sameMember = selectedMember.value?.id === member.id
  selectedMember.value = member
  if (!sameMember) {
    walletList.value = []
    walletError.value = ''
    walletLoaded.value = false
  }
  if (withWallet && canWallet.value) {
    await loadWallet(member.id)
  }
}

async function loadWallet(memberId: string) {
  if (!canWallet.value) return
  walletLoading.value = true
  walletError.value = ''
  try {
    walletList.value = await fetchAdminMemberWalletTransactions(memberId)
    walletLoaded.value = true
  } catch (e) {
    walletList.value = []
    walletLoaded.value = false
    walletError.value = errorText(e, '储值流水加载失败')
  } finally {
    walletLoading.value = false
  }
}

// ---------------- 商品列表 ----------------
const productFilters = reactive({ keyword: '', status: '' })
const productPage = ref(1)
const productTotal = ref(0)
const products = ref<AdminProductItem[]>([])
const productLoading = ref(false)
const productError = ref('')
const productTotalPages = computed(() => Math.max(1, Math.ceil(productTotal.value / PAGE_SIZE)))
const productLoaded = ref(false)

async function loadProducts() {
  if (!canProduct.value) return
  productLoading.value = true
  productError.value = ''
  try {
    const res = await fetchAdminProducts({
      keyword: productFilters.keyword,
      status: productFilters.status,
      page: productPage.value,
      pageSize: PAGE_SIZE,
    })
    products.value = res.list ?? []
    productTotal.value = res.total ?? 0
    productLoaded.value = true
  } catch (e) {
    products.value = []
    productTotal.value = 0
    productError.value = errorText(e, '加载失败，请稍后重试')
  } finally {
    productLoading.value = false
  }
}

function applyProductFilters() {
  productPage.value = 1
  selectedProduct.value = null
  loadProducts()
}

function resetProductFilters() {
  productFilters.keyword = ''
  productFilters.status = ''
  applyProductFilters()
}

function goProductPage(page: number) {
  if (page < 1 || page > productTotalPages.value || page === productPage.value) return
  productPage.value = page
  loadProducts()
}

// ---------------- 商品适用门店 ----------------
const selectedProduct = ref<AdminProductItem | null>(null)
const storesList = ref<AdminProductStore[]>([])
const storesLoading = ref(false)
const storesError = ref('')

async function openProductStores(product: AdminProductItem, force = false) {
  if (!canProductStores.value) return
  if (!force && selectedProduct.value?.id === product.id && !storesError.value && !storesLoading.value) {
    selectedProduct.value = null
    storesList.value = []
    return
  }
  selectedProduct.value = product
  storesLoading.value = true
  storesError.value = ''
  storesList.value = []
  try {
    storesList.value = await fetchAdminProductStores(product.id)
  } catch (e) {
    storesList.value = []
    storesError.value = errorText(e, '适用门店加载失败')
  } finally {
    storesLoading.value = false
  }
}

// ---------------- 写操作公共状态 ----------------
const modalSaving = ref(false)
const storeOptions = ref<AdminStoreOption[]>([])

async function ensureStoreOptions() {
  if (storeOptions.value.length) return
  try {
    storeOptions.value = await fetchAdminStoreOptions()
  } catch {
    storeOptions.value = []
  }
}

function syncSelectedMember() {
  if (!selectedMember.value) return
  const found = members.value.find((m) => m.id === selectedMember.value?.id)
  selectedMember.value = found ?? null
  if (!found) {
    walletList.value = []
    walletError.value = ''
    walletLoaded.value = false
  }
}

function syncSelectedProduct() {
  if (!selectedProduct.value) return
  const found = products.value.find((p) => p.id === selectedProduct.value?.id)
  selectedProduct.value = found ?? null
  if (!found) {
    storesList.value = []
    storesError.value = ''
  }
}

function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `RECHARGE:${crypto.randomUUID()}`
  }
  return `RECHARGE:${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

// ---------------- 会员新增 / 编辑 / 注销 ----------------
const memberModalOpen = ref(false)
const memberModalMode = ref<'create' | 'edit'>('create')
const memberModalError = ref('')
const memberLegacyLevelName = ref('')
const memberForm = reactive({
  id: '',
  name: '',
  phone: '',
  memberNo: '',
  levelId: '',
  storeId: '',
})
const memberLegacyLevelLabel = computed(() => {
  const id = memberForm.levelId
  if (!id || levels.value.some((lv) => lv.id === id)) return ''
  return memberLegacyLevelName.value || id
})

function openMemberCreate() {
  memberModalMode.value = 'create'
  memberModalError.value = ''
  memberLegacyLevelName.value = ''
  Object.assign(memberForm, { id: '', name: '', phone: '', memberNo: '', levelId: '', storeId: '' })
  memberModalOpen.value = true
  ensureStoreOptions()
}

function openMemberEdit(member: AdminMemberItem) {
  memberModalMode.value = 'edit'
  memberModalError.value = ''
  memberLegacyLevelName.value = member.levelName ?? ''
  Object.assign(memberForm, {
    id: member.id,
    name: member.name,
    phone: member.phone,
    memberNo: member.memberNo,
    levelId: member.levelId ?? '',
    storeId: member.storeId ?? '',
  })
  memberModalOpen.value = true
  ensureStoreOptions()
}

async function submitMemberForm() {
  if (modalSaving.value) return
  const name = memberForm.name.trim()
  const phone = memberForm.phone.trim()
  if (!name) {
    memberModalError.value = '请输入会员姓名'
    return
  }
  if (!phone) {
    memberModalError.value = '请输入手机号'
    return
  }
  memberModalError.value = ''
  modalSaving.value = true
  try {
    const payload: AdminMemberPayload = {
      name,
      phone,
      memberNo: memberForm.memberNo.trim() || null,
      levelId: memberForm.levelId || null,
      storeId: memberForm.storeId || null,
    }
    if (memberModalMode.value === 'create') {
      await createAdminMember(payload)
      memberPage.value = 1
    } else {
      await updateAdminMember(memberForm.id, payload)
    }
    memberModalOpen.value = false
    ElMessage.success(memberModalMode.value === 'create' ? '会员创建成功' : '会员信息已更新')
    await loadMembers()
    syncSelectedMember()
  } catch (e) {
    memberModalError.value = errorText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

async function handleDeleteMember(member: AdminMemberItem) {
  if (member.status === 0) {
    ElMessage.warning('该会员已注销')
    return
  }
  const ok = window.confirm(
    `确认注销会员「${member.name}」（${member.memberNo}）？\n注销为软注销：仅当储值余额为 0 时允许，历史储值流水保留。`,
  )
  if (!ok) return
  try {
    await deleteAdminMember(member.id)
    ElMessage.success('会员已注销')
    if (selectedMember.value?.id === member.id) closeMemberDetail()
    await loadMembers()
    syncSelectedMember()
  } catch (e) {
    ElMessage.error(errorText(e, '注销失败'))
  }
}

// ---------------- 储值充值 ----------------
const rechargeModalOpen = ref(false)
const rechargeTarget = ref<AdminMemberItem | null>(null)
const rechargeYuan = ref('')
const rechargeError = ref('')
const rechargeKey = ref('')

function openRecharge(member: AdminMemberItem) {
  if (member.status === 0) {
    ElMessage.warning('会员已注销，无法充值')
    return
  }
  rechargeTarget.value = member
  rechargeYuan.value = ''
  rechargeError.value = ''
  rechargeKey.value = newIdempotencyKey()
  rechargeModalOpen.value = true
}

async function submitRecharge() {
  if (modalSaving.value || !rechargeTarget.value) return
  const yuan = Number(rechargeYuan.value)
  if (!Number.isFinite(yuan) || yuan <= 0) {
    rechargeError.value = '请输入大于 0 的充值金额'
    return
  }
  const amount = Math.round(yuan * 100)
  if (amount <= 0 || amount > 100000) {
    rechargeError.value = '单笔充值金额必须大于 0 且不超过 1000 元'
    return
  }
  rechargeError.value = ''
  modalSaving.value = true
  try {
    const targetId = rechargeTarget.value.id
    await rechargeAdminMember(targetId, { amount, idempotencyKey: rechargeKey.value })
    rechargeModalOpen.value = false
    ElMessage.success(`充值成功，本次充值 ${fenToYuan(amount)}`)
    await loadMembers()
    syncSelectedMember()
    if (selectedMember.value?.id === targetId && walletLoaded.value) {
      await loadWallet(targetId)
    }
  } catch (e) {
    rechargeError.value = errorText(e, '充值失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

// ---------------- 会员等级调整 ----------------
const levelAssignOpen = ref(false)
const levelAssignTarget = ref<AdminMemberItem | null>(null)
const levelAssignValue = ref('')
const levelAssignError = ref('')

function openLevelAssign(member: AdminMemberItem) {
  levelAssignTarget.value = member
  levelAssignValue.value = member.levelId ?? ''
  levelAssignError.value = ''
  levelAssignOpen.value = true
  if (!levels.value.length) loadLevels()
}

async function submitLevelAssign() {
  if (modalSaving.value || !levelAssignTarget.value) return
  if (!levelAssignValue.value) {
    levelAssignError.value = '请选择目标等级'
    return
  }
  levelAssignError.value = ''
  modalSaving.value = true
  try {
    await updateAdminMemberLevel(levelAssignTarget.value.id, levelAssignValue.value)
    levelAssignOpen.value = false
    ElMessage.success('会员等级已调整')
    await loadMembers()
    syncSelectedMember()
  } catch (e) {
    levelAssignError.value = errorText(e, '调整失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

// ---------------- 会员等级定义设置 ----------------
const levelSettingsOpen = ref(false)
const levelSettingsId = ref('')
const levelSettingsError = ref('')
const levelSettingsForm = reactive({
  name: '',
  discountRate: '95',
  upgradeCondition: '',
})

function openLevelSettings() {
  levelSettingsError.value = ''
  levelSettingsId.value = ''
  levelSettingsForm.name = ''
  levelSettingsForm.discountRate = '95'
  levelSettingsForm.upgradeCondition = ''
  levelSettingsOpen.value = true
  if (!levels.value.length) loadLevels()
}

function onLevelSettingsSelect() {
  const lv = levels.value.find((item) => item.id === levelSettingsId.value)
  if (!lv) {
    levelSettingsForm.name = ''
    levelSettingsForm.discountRate = '95'
    levelSettingsForm.upgradeCondition = ''
    return
  }
  levelSettingsForm.name = lv.name
  levelSettingsForm.discountRate = lv.discountRate != null ? String(lv.discountRate) : ''
  levelSettingsForm.upgradeCondition = lv.upgradeCondition ?? ''
}

async function submitLevelSettings() {
  if (modalSaving.value) return
  if (!levelSettingsId.value) {
    levelSettingsError.value = '请选择要编辑的等级'
    return
  }
  const name = levelSettingsForm.name.trim()
  if (!name) {
    levelSettingsError.value = '请输入等级名称'
    return
  }
  const rate = Number(levelSettingsForm.discountRate)
  if (!Number.isInteger(rate) || rate < 1 || rate > 100) {
    levelSettingsError.value = '折扣率须为 1-100 的整数'
    return
  }
  levelSettingsError.value = ''
  modalSaving.value = true
  try {
    await updateAdminMemberLevelDef(levelSettingsId.value, {
      name,
      discountRate: rate,
      upgradeCondition: levelSettingsForm.upgradeCondition.trim() || null,
    })
    levelSettingsOpen.value = false
    ElMessage.success('会员等级设置已保存')
    await loadLevels()
    await loadMembers()
    syncSelectedMember()
  } catch (e) {
    levelSettingsError.value = errorText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

// ---------------- 商品新增 / 编辑 / 上下架 / 删除 ----------------
const productModalOpen = ref(false)
const productModalMode = ref<'create' | 'edit'>('create')
const productModalError = ref('')
const productForm = reactive({
  id: '',
  name: '',
  category: '',
  priceYuan: '',
  sortNo: 0,
  spec: '',
  color: '',
  imageUrl: '',
  status: 'ON',
})

function openProductCreate() {
  productModalMode.value = 'create'
  productModalError.value = ''
  Object.assign(productForm, {
    id: '',
    name: '',
    category: '',
    priceYuan: '',
    sortNo: 0,
    spec: '',
    color: '',
    imageUrl: '',
    status: 'ON',
  })
  productModalOpen.value = true
}

function openProductEdit(product: AdminProductItem) {
  productModalMode.value = 'edit'
  productModalError.value = ''
  Object.assign(productForm, {
    id: product.id,
    name: product.name,
    category: product.category ?? '',
    priceYuan: (product.price / 100).toFixed(2),
    sortNo: product.sortNo,
    spec: product.spec ?? '',
    color: product.color ?? '',
    imageUrl: product.imageUrl ?? '',
    status: product.status === 'OFF' ? 'OFF' : 'ON',
  })
  productModalOpen.value = true
}

async function submitProductForm() {
  if (modalSaving.value) return
  const name = productForm.name.trim()
  if (!name) {
    productModalError.value = '请输入商品名称'
    return
  }
  const yuan = Number(productForm.priceYuan)
  if (!Number.isFinite(yuan) || yuan < 0) {
    productModalError.value = '请输入不小于 0 的售价'
    return
  }
  const price = Math.round(yuan * 100)
  const sortNo = Number.isFinite(Number(productForm.sortNo)) ? Math.trunc(Number(productForm.sortNo)) : 0
  productModalError.value = ''
  modalSaving.value = true
  try {
    const payload: AdminProductPayload = {
      name,
      category: productForm.category.trim() || null,
      price,
      color: productForm.color.trim() || null,
      sortNo,
      spec: productForm.spec.trim() || null,
      imageUrl: productForm.imageUrl.trim() || null,
    }
    if (productModalMode.value === 'create') {
      await createAdminProduct({ ...payload, status: productForm.status })
      productPage.value = 1
    } else {
      await updateAdminProduct(productForm.id, payload)
    }
    productModalOpen.value = false
    ElMessage.success(productModalMode.value === 'create' ? '商品创建成功' : '商品信息已更新')
    await loadProducts()
    syncSelectedProduct()
  } catch (e) {
    productModalError.value = errorText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

async function toggleProductStatus(product: AdminProductItem) {
  const next = product.status === 'ON' ? 'OFF' : 'ON'
  try {
    await updateAdminProductStatus(product.id, next)
    ElMessage.success(next === 'ON' ? '商品已上架' : '商品已下架')
    await loadProducts()
    syncSelectedProduct()
  } catch (e) {
    ElMessage.error(errorText(e, '操作失败'))
  }
}

async function handleDeleteProduct(product: AdminProductItem) {
  const ok = window.confirm(
    `确认删除商品「${product.name}」？\n已被订单明细引用的商品禁止删除，只能下架。`,
  )
  if (!ok) return
  try {
    await deleteAdminProduct(product.id)
    ElMessage.success('商品已删除')
    if (selectedProduct.value?.id === product.id) {
      selectedProduct.value = null
      storesList.value = []
      storesError.value = ''
    }
    await loadProducts()
    syncSelectedProduct()
  } catch (e) {
    ElMessage.error(errorText(e, '删除失败'))
  }
}

// ---------------- 商品适用门店调整 ----------------
const productStoresModalOpen = ref(false)
const productStoresTarget = ref<AdminProductItem | null>(null)
const productStoresSelected = ref<string[]>([])
const productStoresLoading = ref(false)
const productStoresError = ref('')

async function openProductStoresEdit(product: AdminProductItem) {
  productStoresTarget.value = product
  productStoresSelected.value = []
  productStoresError.value = ''
  productStoresModalOpen.value = true
  productStoresLoading.value = true
  try {
    const [current] = await Promise.all([
      fetchAdminProductStores(product.id),
      ensureStoreOptions(),
    ])
    productStoresSelected.value = current.filter((s) => s.status === 1).map((s) => s.storeId)
  } catch (e) {
    productStoresError.value = errorText(e, '适用门店加载失败')
  } finally {
    productStoresLoading.value = false
  }
}

async function submitProductStoresEdit() {
  if (modalSaving.value || !productStoresTarget.value) return
  productStoresError.value = ''
  modalSaving.value = true
  try {
    const target = productStoresTarget.value
    const result = await updateAdminProductStores(target.id, [...productStoresSelected.value])
    productStoresModalOpen.value = false
    ElMessage.success('适用门店已更新')
    if (selectedProduct.value?.id === target.id) {
      selectedProduct.value = target
      storesList.value = result
      storesError.value = ''
    }
  } catch (e) {
    productStoresError.value = errorText(e, '保存失败，请稍后重试')
  } finally {
    modalSaving.value = false
  }
}

// ---------------- 页签 ----------------
function switchTab(tab: TabKey) {
  if (tab === 'member' && !canMember.value) return
  if (tab === 'product' && !canProduct.value) return
  activeTab.value = tab
  if (tab === 'product' && !productLoaded.value && !productLoading.value) {
    loadProducts()
  }
}

onMounted(() => {
  if (canMember.value) {
    loadMembers()
    if (canLevels.value) loadLevels()
  } else if (canProduct.value) {
    activeTab.value = 'product'
    loadProducts()
  }
})
</script>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  margin-bottom: 16px;
}
h2 {
  font-family: var(--font-serif);
  font-size: 22px;
  margin: 0 0 4px;
  font-weight: 500;
}
.page-head p {
  margin: 0;
  font-size: 12px;
  color: var(--ink-soft);
}
.readonly-tag {
  font-size: 11px;
  color: var(--ink-soft);
  border: 1px solid var(--line);
  border-radius: 2px;
  padding: 3px 10px;
}
.tabs {
  display: flex;
  gap: 4px;
  padding: 0 12px;
  margin-bottom: 14px;
}
.tab-btn {
  font-family: inherit;
  font-size: 14px;
  color: var(--ink-soft);
  background: transparent;
  border: none;
  border-bottom: 2px solid transparent;
  padding: 11px 18px;
  cursor: pointer;
  transition: color 0.15s ease, border-color 0.15s ease;
}
.tab-btn:hover {
  color: var(--ink);
}
.tab-btn.active {
  color: var(--cinnabar);
  border-bottom-color: var(--cinnabar);
  font-weight: 500;
}
.tab-panel {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 12px;
  padding: 14px 16px;
}
.field {
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 150px;
}
.field.grow {
  flex: 1;
  min-width: 220px;
}
.field span {
  font-size: 11px;
  color: var(--ink-soft);
}
.input {
  font-family: inherit;
  font-size: 13px;
  color: var(--ink);
  background: rgba(255, 255, 255, 0.55);
  border: 1px solid var(--line);
  border-radius: 3px;
  padding: 7px 10px;
  outline: none;
  height: 34px;
}
.input:focus {
  border-color: var(--cinnabar);
}
.filter-actions {
  display: flex;
  gap: 8px;
}
.btn {
  font-family: inherit;
  font-size: 12px;
  color: var(--ink);
  background: transparent;
  border: 1px solid var(--line-strong);
  border-radius: 3px;
  padding: 7px 14px;
  cursor: pointer;
  height: 34px;
  white-space: nowrap;
  transition: border-color 0.15s ease, color 0.15s ease, background 0.15s ease;
}
.btn:hover:not(:disabled) {
  border-color: var(--cinnabar);
  color: var(--cinnabar);
}
.btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}
.btn.primary {
  color: var(--paper-card);
  background: var(--cinnabar);
  border-color: var(--cinnabar);
}
.btn.primary:hover:not(:disabled) {
  background: var(--cinnabar-deep);
  border-color: var(--cinnabar-deep);
  color: var(--paper-card);
}
.btn.sm {
  height: 28px;
  padding: 3px 10px;
  font-size: 11px;
}
.link-btn {
  font-family: inherit;
  font-size: 12px;
  color: var(--cinnabar);
  background: transparent;
  border: none;
  padding: 0;
  cursor: pointer;
}
.link-btn:hover {
  text-decoration: underline;
}
.panel {
  padding: 8px 16px 14px;
  min-width: 0;
}
.detail-panel {
  padding: 16px 18px;
}
.detail-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 12px;
}
.detail-head strong {
  font-family: var(--font-serif);
  font-size: 16px;
  font-weight: 600;
}
.detail-sub {
  margin-left: 10px;
  font-size: 11px;
  color: var(--ink-faint);
}
.detail-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px 20px;
  margin: 0;
}
.detail-grid dt {
  font-size: 11px;
  color: var(--ink-faint);
  margin-bottom: 4px;
}
.detail-grid dd {
  margin: 0;
  font-size: 13px;
  color: var(--ink);
}
.detail-grid dd small {
  margin-left: 6px;
  font-size: 11px;
  color: var(--ink-faint);
}
.wallet-block {
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px dashed var(--line);
}
.wallet-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
  font-family: var(--font-serif);
  font-size: 14px;
}
.store-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.store-chip {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  font-size: 12px;
  padding: 5px 10px;
  border: 1px solid var(--line);
  border-radius: 3px;
  background: rgba(255, 255, 255, 0.4);
}
.store-chip small {
  font-size: 10px;
  color: var(--ink-faint);
}
.store-chip.off {
  opacity: 0.55;
}
.table-wrap {
  overflow-x: auto;
}
.table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
.table th {
  text-align: left;
  font-weight: 500;
  font-size: 11px;
  color: var(--ink-soft);
  padding: 10px 10px;
  border-bottom: 1px solid var(--line);
  white-space: nowrap;
}
.table td {
  padding: 10px 10px;
  border-bottom: 1px dashed var(--line);
  color: var(--ink);
  white-space: nowrap;
  vertical-align: middle;
}
.table tbody tr:last-child td {
  border-bottom: none;
}
.table tbody tr.selected {
  background: rgba(178, 58, 46, 0.04);
}
.table .right {
  text-align: right;
}
.table .num {
  font-variant-numeric: tabular-nums;
}
.table .mono {
  font-family: 'SFMono-Regular', Consolas, monospace;
  font-size: 12px;
  color: var(--ink-soft);
}
.table .muted {
  color: var(--ink-faint);
  font-size: 12px;
}
.table .strong {
  font-weight: 600;
}
.table .em {
  color: var(--cinnabar);
  font-weight: 600;
}
.table .in {
  color: var(--success);
  font-weight: 600;
}
.table .out {
  color: var(--cinnabar);
  font-weight: 600;
}
.color-dot {
  display: inline-block;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  margin-right: 7px;
  border: 1px solid rgba(0, 0, 0, 0.12);
  vertical-align: middle;
}
.tag {
  display: inline-block;
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 2px;
  border: 1px solid var(--line);
}
.tag.success {
  color: var(--success);
  border-color: rgba(74, 124, 89, 0.4);
  background: rgba(74, 124, 89, 0.07);
}
.tag.muted {
  color: var(--ink-faint);
  background: rgba(120, 105, 80, 0.06);
}
.row-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.head-actions,
.detail-head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.btn.danger {
  color: var(--danger);
  border-color: rgba(178, 58, 46, 0.4);
}
.btn.danger:hover:not(:disabled) {
  color: var(--paper-card);
  background: var(--danger);
  border-color: var(--danger);
}
.modal-mask {
  position: fixed;
  inset: 0;
  background: rgba(43, 38, 32, 0.4);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 100;
}
.modal {
  width: min(560px, 92vw);
  max-height: 90vh;
  overflow: auto;
  padding: 18px 20px;
  box-shadow: 0 8px 32px rgba(43, 38, 32, 0.18);
}
.modal-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
  font-family: var(--font-serif);
  font-size: 16px;
}
.modal-hint {
  font-size: 11px;
  color: var(--ink-faint);
  line-height: 1.6;
  margin: 0 0 12px;
}
.modal-error {
  font-size: 12px;
  color: var(--danger);
  background: rgba(178, 58, 46, 0.08);
  border: 1px solid var(--danger);
  border-radius: 4px;
  padding: 8px 10px;
  margin: 0 0 12px;
}
.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
  margin: 12px 0 16px;
}
.form-grid label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
  color: var(--ink-soft);
}
.form-grid label.span-2 {
  grid-column: 1 / -1;
}
.form-grid input,
.form-grid select {
  font: inherit;
  font-size: 13px;
  padding: 6px 8px;
  border: 1px solid var(--line-strong);
  border-radius: 4px;
  background: var(--paper);
  color: var(--ink);
  height: 34px;
}
.form-grid input:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
.modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
.check-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px 14px;
  margin: 12px 0 16px;
  max-height: 320px;
  overflow: auto;
}
.check-item {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--ink);
  padding: 6px 8px;
  border: 1px solid var(--line);
  border-radius: 4px;
  background: rgba(255, 255, 255, 0.45);
  cursor: pointer;
}
.check-item input {
  accent-color: var(--cinnabar);
}
.check-grid .inline-empty {
  grid-column: 1 / -1;
  justify-content: center;
}
.pager {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-top: 12px;
  margin-top: 4px;
  border-top: 1px solid var(--line);
  font-size: 12px;
  color: var(--ink-soft);
}
.pager-btns {
  display: flex;
  gap: 8px;
}
.state-card {
  padding: 42px 20px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  font-size: 13px;
  color: var(--ink-soft);
}
.state-card strong {
  font-family: var(--font-serif);
  font-size: 15px;
  font-weight: 600;
  color: var(--ink);
}
.state-card.error strong {
  color: var(--cinnabar);
}
.state-card p {
  margin: 0;
  font-size: 12px;
  color: var(--ink-soft);
}
.inline-loading,
.inline-empty,
.inline-error {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 14px 4px;
  font-size: 12px;
  color: var(--ink-soft);
}
.inline-error {
  color: var(--cinnabar);
  justify-content: space-between;
}
.spinner {
  width: 20px;
  height: 20px;
  border: 2px solid var(--line);
  border-top-color: var(--cinnabar);
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
.spinner.small {
  width: 14px;
  height: 14px;
  border-width: 2px;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
@media (max-width: 1000px) {
  .detail-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
