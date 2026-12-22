<template>
  <div class="store-terminal">
    <div class="page-head">
      <div>
        <h2>门店与终端</h2>
        <p>青禾支付云 · 管理后台门店与终端管理</p>
      </div>
      <div class="head-actions">
        <button
          v-if="activeTab === 'store' && canStores && canStoreEdit"
          type="button"
          class="btn primary"
          @click="openStoreCreate"
        >
          新增门店
        </button>
        <button
          v-if="activeTab === 'device' && canDevices && canDeviceEdit"
          type="button"
          class="btn primary"
          @click="openDeviceCreate"
        >
          新增设备
        </button>
      </div>
    </div>

    <div v-if="!canStores && !canDevices" class="state-card paper-card">
      <strong>暂无访问权限</strong>
      <p>当前账号没有门店或终端设备的查看权限。</p>
    </div>

    <template v-else>
      <div class="tabs paper-card">
        <button
          v-if="canStores"
          type="button"
          class="tab-btn"
          :class="{ active: activeTab === 'store' }"
          @click="switchTab('store')"
        >
          门店
        </button>
        <button
          v-if="canDevices"
          type="button"
          class="tab-btn"
          :class="{ active: activeTab === 'device' }"
          @click="switchTab('device')"
        >
          终端设备
        </button>
      </div>

      <!-- ============ 门店 ============ -->
      <section v-if="activeTab === 'store' && canStores" class="tab-panel">
        <div class="filters paper-card">
          <label class="field grow">
            <span>关键词</span>
            <input
              v-model="storeFilters.keyword"
              class="input"
              placeholder="门店编码 / 名称"
              @keyup.enter="applyStoreFilters"
            />
          </label>
          <label class="field">
            <span>门店状态</span>
            <select v-model="storeFilters.status" class="input" @change="applyStoreFilters">
              <option value="">全部状态</option>
              <option value="OPEN">营业中</option>
              <option value="CLOSED">已关店</option>
              <option value="SUSPENDED">暂停营业</option>
            </select>
          </label>
          <div class="filter-actions">
            <button type="button" class="btn primary" @click="applyStoreFilters">查询</button>
            <button type="button" class="btn" @click="resetStoreFilters">重置</button>
          </div>
        </div>

        <!-- 门店详情 -->
        <div v-if="selectedStoreId" class="detail-panel paper-card">
          <div class="detail-head">
            <div>
              <strong>{{ selectedStore?.name || selectedStoreId }}</strong>
              <span v-if="selectedStore" class="detail-sub">
                {{ selectedStore.code }} · {{ selectedStore.id }}
              </span>
            </div>
            <div class="detail-head-actions">
              <template v-if="canStoreEdit && selectedStore">
                <button type="button" class="btn sm" @click="openStoreEdit(selectedStore)">编辑门店</button>
                <button type="button" class="btn sm danger" @click="handleDeleteStore(selectedStore)">删除门店</button>
              </template>
              <button type="button" class="link-btn" @click="closeStoreDetail">收起</button>
            </div>
          </div>

          <div v-if="storeDetailLoading" class="inline-loading">
            <span class="spinner small" />
            <span>正在加载门店详情…</span>
          </div>
          <div v-else-if="storeDetailError" class="inline-error">
            <span>{{ storeDetailError }}</span>
            <button type="button" class="link-btn" @click="retryStoreDetail">重试</button>
          </div>
          <template v-else-if="selectedStore">
            <dl class="detail-grid">
              <div>
                <dt>门店编码</dt>
                <dd class="mono">{{ selectedStore.code }}</dd>
              </div>
              <div>
                <dt>门店类型</dt>
                <dd>{{ storeTypeLabel(selectedStore.type) }}</dd>
              </div>
              <div>
                <dt>状态</dt>
                <dd>
                  <span class="tag" :class="storeStatusClass(selectedStore.status)">
                    {{ storeStatusLabel(selectedStore.status) }}
                  </span>
                </dd>
              </div>
              <div>
                <dt>地址</dt>
                <dd>{{ selectedStore.address || '—' }}</dd>
              </div>
              <div>
                <dt>区域</dt>
                <dd>{{ selectedStore.regionId || '—' }}</dd>
              </div>
              <div>
                <dt>今日售罄日期</dt>
                <dd>{{ selectedStore.soldOutDate || '—' }}</dd>
              </div>
              <div>
                <dt>当日营业额</dt>
                <dd class="num em">{{ fenToYuan(selectedStore.todayAmount) }}</dd>
              </div>
              <div>
                <dt>订单记录数</dt>
                <dd class="num">{{ selectedStore.orderCount }}</dd>
              </div>
              <div>
                <dt>成员数</dt>
                <dd class="num">{{ selectedStore.memberCount }}</dd>
              </div>
              <div>
                <dt>设备数</dt>
                <dd class="num">{{ selectedStore.deviceCount }}</dd>
              </div>
              <div>
                <dt>创建时间</dt>
                <dd>{{ selectedStore.createdAt || '—' }}</dd>
              </div>
            </dl>

            <div v-if="canStoreMembers" class="members-block">
              <div class="block-head">
                <span>门店成员</span>
                <small>共 {{ memberTotal }} 人</small>
                <button
                  v-if="canMemberEdit"
                  type="button"
                  class="btn sm primary block-add"
                  @click="openMemberCreate"
                >
                  新增成员
                </button>
              </div>
              <div v-if="memberLoading" class="inline-loading">
                <span class="spinner small" />
                <span>正在加载门店成员…</span>
              </div>
              <div v-else-if="memberError" class="inline-error">
                <span>{{ memberError }}</span>
                <button type="button" class="link-btn" @click="loadMembers(selectedStore.id, memberPage)">重试</button>
              </div>
              <div v-else-if="!members.length" class="inline-empty">该门店暂无成员</div>
              <template v-else>
                <div class="table-wrap">
                  <table class="table">
                    <thead>
                      <tr>
                        <th>账号</th>
                        <th>姓名</th>
                        <th>手机号</th>
                        <th>店内角色</th>
                        <th>状态</th>
                        <th>加入时间</th>
                        <th v-if="canMemberEdit">操作</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr v-for="m in members" :key="m.userId">
                        <td class="mono">{{ m.userName || m.userId }}</td>
                        <td class="strong">{{ m.realName || '—' }}</td>
                        <td class="num">{{ m.phone || '—' }}</td>
                        <td>{{ roleLabel(m.inStoreRole) }}</td>
                        <td>
                          <span class="tag" :class="m.status === 1 ? 'success' : 'muted'">
                            {{ m.status === 1 ? '启用' : '停用' }}
                          </span>
                        </td>
                        <td class="muted">{{ m.createdAt || '—' }}</td>
                        <td v-if="canMemberEdit">
                          <div class="row-actions">
                            <button type="button" class="btn sm" @click="openMemberEdit(m)">编辑</button>
                            <button type="button" class="btn sm danger" @click="handleDeleteMember(m)">移除</button>
                          </div>
                        </td>
                      </tr>
                    </tbody>
                  </table>
                </div>
                <div class="pager">
                  <span>第 {{ memberPage }} / {{ memberTotalPages }} 页</span>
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
          </template>
        </div>

        <div class="paper-card panel">
          <div v-if="storeLoading" class="state-card">
            <span class="spinner" />
            <span>正在加载门店列表…</span>
          </div>
          <div v-else-if="storeError" class="state-card error">
            <strong>门店列表加载失败</strong>
            <p>{{ storeError }}</p>
            <button type="button" class="btn primary" @click="loadStores">重试</button>
          </div>
          <div v-else-if="!stores.length" class="state-card">
            <strong>暂无门店</strong>
            <p>没有符合筛选条件的门店记录。</p>
          </div>
          <template v-else>
            <div class="table-wrap">
              <table class="table">
                <thead>
                  <tr>
                    <th>门店编码</th>
                    <th>门店名称</th>
                    <th>类型</th>
                    <th>地址</th>
                    <th>状态</th>
                    <th class="right">当日营业额</th>
                    <th>创建时间</th>
                    <th>操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="s in stores" :key="s.id" :class="{ selected: selectedStoreId === s.id }">
                    <td class="mono">{{ s.code }}</td>
                    <td class="strong">{{ s.name }}</td>
                    <td>{{ storeTypeLabel(s.type) }}</td>
                    <td class="ellipsis">{{ s.address || '—' }}</td>
                    <td>
                      <span class="tag" :class="storeStatusClass(s.status)">
                        {{ storeStatusLabel(s.status) }}
                      </span>
                    </td>
                    <td class="right num em">{{ fenToYuan(s.todayAmount) }}</td>
                    <td class="muted">{{ s.createdAt || '—' }}</td>
                    <td>
                      <div class="row-actions">
                        <button type="button" class="btn sm" @click="openStoreDetail(s)">
                          {{ selectedStoreId === s.id ? '收起详情' : '详情' }}
                        </button>
                        <button v-if="canStoreEdit" type="button" class="btn sm" @click="openStoreEdit(s)">
                          编辑
                        </button>
                        <button
                          v-if="canStoreEdit"
                          type="button"
                          class="btn sm danger"
                          @click="handleDeleteStore(s)"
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
              <span>共 {{ storeTotal }} 条 · 第 {{ storePage }} / {{ storeTotalPages }} 页</span>
              <div class="pager-btns">
                <button
                  type="button"
                  class="btn sm"
                  :disabled="storePage <= 1 || storeLoading"
                  @click="goStorePage(storePage - 1)"
                >
                  上一页
                </button>
                <button
                  type="button"
                  class="btn sm"
                  :disabled="storePage >= storeTotalPages || storeLoading"
                  @click="goStorePage(storePage + 1)"
                >
                  下一页
                </button>
              </div>
            </div>
          </template>
        </div>
      </section>

      <!-- ============ 终端设备 ============ -->
      <section v-if="activeTab === 'device' && canDevices" class="tab-panel">
        <div class="filters paper-card">
          <label class="field grow">
            <span>关键词</span>
            <input
              v-model="deviceFilters.keyword"
              class="input"
              placeholder="设备名称 / 编号"
              @keyup.enter="applyDeviceFilters"
            />
          </label>
          <label class="field">
            <span>设备类型</span>
            <select v-model="deviceFilters.type" class="input" @change="applyDeviceFilters">
              <option value="">全部类型</option>
              <option value="POS">收银机（POS）</option>
              <option value="QRCODE">收款码</option>
              <option value="TABLET">平板</option>
              <option value="PRINTER">打印机</option>
            </select>
          </label>
          <label class="field">
            <span>在线状态</span>
            <select v-model="deviceFilters.status" class="input" @change="applyDeviceFilters">
              <option value="">全部状态</option>
              <option value="ONLINE">在线</option>
              <option value="OFFLINE">离线</option>
            </select>
          </label>
          <div class="filter-actions">
            <button type="button" class="btn primary" @click="applyDeviceFilters">查询</button>
            <button type="button" class="btn" @click="resetDeviceFilters">重置</button>
          </div>
        </div>

        <!-- 设备事件 -->
        <div v-if="selectedDevice" class="detail-panel paper-card">
          <div class="detail-head">
            <div>
              <strong>{{ selectedDevice.name }} · 设备事件</strong>
              <span class="detail-sub">
                {{ selectedDevice.code || selectedDevice.id }} · {{ deviceTypeLabel(selectedDevice.type) }}
              </span>
            </div>
            <button type="button" class="link-btn" @click="closeDeviceEvents">收起</button>
          </div>
          <div v-if="eventsLoading" class="inline-loading">
            <span class="spinner small" />
            <span>正在加载设备事件…</span>
          </div>
          <div v-else-if="eventsError" class="inline-error">
            <span>{{ eventsError }}</span>
            <button type="button" class="link-btn" @click="loadDeviceEvents(selectedDevice, true)">重试</button>
          </div>
          <div v-else-if="!eventsList.length" class="inline-empty">该设备暂无事件记录</div>
          <div v-else class="table-wrap">
            <table class="table">
              <thead>
                <tr>
                  <th>时间</th>
                  <th>事件类型</th>
                  <th>级别</th>
                  <th>详情</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="e in eventsList" :key="e.id">
                  <td class="muted">{{ e.createdAt || '—' }}</td>
                  <td>{{ eventTypeLabel(e.eventType) }}</td>
                  <td>
                    <span class="tag" :class="levelClass(e.level)">{{ e.level || 'INFO' }}</span>
                  </td>
                  <td class="wrap">{{ e.detail || '—' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="paper-card panel">
          <div v-if="deviceLoading" class="state-card">
            <span class="spinner" />
            <span>正在加载终端设备列表…</span>
          </div>
          <div v-else-if="deviceError" class="state-card error">
            <strong>终端设备列表加载失败</strong>
            <p>{{ deviceError }}</p>
            <button type="button" class="btn primary" @click="loadDevices">重试</button>
          </div>
          <div v-else-if="!devices.length" class="state-card">
            <strong>暂无终端设备</strong>
            <p>没有符合筛选条件的终端设备。</p>
          </div>
          <template v-else>
            <div class="table-wrap">
              <table class="table">
                <thead>
                  <tr>
                    <th>设备名称</th>
                    <th>类型</th>
                    <th>设备编号</th>
                    <th>所属门店</th>
                    <th>状态</th>
                    <th>最近心跳</th>
                    <th>创建时间</th>
                    <th>操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="d in devices" :key="d.id" :class="{ selected: selectedDevice?.id === d.id }">
                    <td class="strong">{{ d.name }}</td>
                    <td>{{ deviceTypeLabel(d.type) }}</td>
                    <td class="mono">{{ d.code || '—' }}</td>
                    <td>{{ d.storeName || d.storeId || '—' }}</td>
                    <td>
                      <span class="tag" :class="deviceStatusClass(d.status)">
                        {{ deviceStatusLabel(d.status) }}
                      </span>
                    </td>
                    <td class="muted">{{ d.lastHeartbeatAt || '—' }}</td>
                    <td class="muted">{{ d.createdAt || '—' }}</td>
                    <td>
                      <div class="row-actions">
                        <button type="button" class="btn sm" @click="loadDeviceEvents(d)">
                          {{ selectedDevice?.id === d.id ? '收起事件' : '查看事件' }}
                        </button>
                        <template v-if="canDeviceEdit">
                          <button type="button" class="btn sm" @click="openDeviceEdit(d)">编辑</button>
                          <button type="button" class="btn sm" @click="toggleDeviceStatus(d)">
                            {{ d.status === 'ONLINE' ? '下线' : '上线' }}
                          </button>
                          <button type="button" class="btn sm danger" @click="handleDeleteDevice(d)">
                            删除
                          </button>
                        </template>
                      </div>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
            <div class="pager">
              <span>共 {{ deviceTotal }} 条 · 第 {{ devicePage }} / {{ deviceTotalPages }} 页</span>
              <div class="pager-btns">
                <button
                  type="button"
                  class="btn sm"
                  :disabled="devicePage <= 1 || deviceLoading"
                  @click="goDevicePage(devicePage - 1)"
                >
                  上一页
                </button>
                <button
                  type="button"
                  class="btn sm"
                  :disabled="devicePage >= deviceTotalPages || deviceLoading"
                  @click="goDevicePage(devicePage + 1)"
                >
                  下一页
                </button>
              </div>
            </div>
          </template>
        </div>
      </section>
    </template>

    <!-- 门店新增 / 编辑弹窗 -->
    <div v-if="storeModalOpen" class="modal-mask" @click.self="storeModalOpen = false">
      <div class="modal paper-card">
        <div class="modal-head">
          <strong>{{ storeModalMode === 'create' ? '新增门店' : '编辑门店' }}</strong>
          <button type="button" class="link-btn" @click="storeModalOpen = false">关闭</button>
        </div>
        <p v-if="storeModalError" class="modal-error">{{ storeModalError }}</p>
        <div class="form-grid">
          <label>门店编码<input v-model="storeForm.code" placeholder="如 GM002" /></label>
          <label>门店名称<input v-model="storeForm.name" placeholder="如 青禾茶饮·xx店" /></label>
          <label>
            门店类型
            <select v-model="storeForm.type">
              <option value="DIRECT">直营</option>
              <option value="FRANCHISE">加盟</option>
            </select>
          </label>
          <label>
            状态
            <select v-model="storeForm.status">
              <option value="OPEN">营业中</option>
              <option value="CLOSED">已关店</option>
              <option value="SUSPENDED">暂停营业</option>
            </select>
          </label>
          <label class="span-2">区域 ID<input v-model="storeForm.regionId" placeholder="可选，如 R001" /></label>
          <label class="span-2">地址<input v-model="storeForm.address" placeholder="可选" /></label>
        </div>
        <div class="modal-actions">
          <button type="button" class="btn" @click="storeModalOpen = false">取消</button>
          <button type="button" class="btn primary" :disabled="modalSaving" @click="submitStoreForm">
            {{ modalSaving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 门店成员新增 / 编辑弹窗 -->
    <div v-if="memberModalOpen" class="modal-mask" @click.self="memberModalOpen = false">
      <div class="modal paper-card">
        <div class="modal-head">
          <strong>{{ memberModalMode === 'create' ? '新增门店成员' : '编辑门店成员' }}</strong>
          <button type="button" class="link-btn" @click="memberModalOpen = false">关闭</button>
        </div>
        <p class="modal-hint">
          新增成员将同时创建登录账号与门店角色授权；初始密码为 123456，登录账号为手机号。
        </p>
        <p v-if="memberModalError" class="modal-error">{{ memberModalError }}</p>
        <div class="form-grid">
          <label>
            姓名
            <input v-model="memberForm.realName" :disabled="memberModalMode === 'edit'" placeholder="真实姓名" />
          </label>
          <label>
            手机号
            <input v-model="memberForm.phone" :disabled="memberModalMode === 'edit'" placeholder="11 位手机号" />
          </label>
          <label>
            店内角色
            <select v-model="memberForm.inStoreRole">
              <option value="MANAGER">店长</option>
              <option value="CLERK">店员</option>
            </select>
          </label>
          <label v-if="memberModalMode === 'edit'">
            账号状态
            <select v-model.number="memberForm.status">
              <option :value="1">启用</option>
              <option :value="0">停用</option>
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

    <!-- 设备新增 / 编辑弹窗 -->
    <div v-if="deviceModalOpen" class="modal-mask" @click.self="deviceModalOpen = false">
      <div class="modal paper-card">
        <div class="modal-head">
          <strong>{{ deviceModalMode === 'create' ? '新增终端设备' : '编辑终端设备' }}</strong>
          <button type="button" class="link-btn" @click="deviceModalOpen = false">关闭</button>
        </div>
        <p v-if="deviceModalError" class="modal-error">{{ deviceModalError }}</p>
        <div class="form-grid">
          <label>
            所属门店
            <select v-model="deviceForm.storeId">
              <option value="">请选择门店</option>
              <option v-for="s in storeOptions" :key="s.id" :value="s.id">
                {{ s.name }}（{{ s.code }}）
              </option>
            </select>
          </label>
          <label>
            设备类型
            <select v-model="deviceForm.type">
              <option value="POS">收银机（POS）</option>
              <option value="QRCODE">收款码</option>
              <option value="TABLET">平板</option>
              <option value="PRINTER">打印机</option>
            </select>
          </label>
          <label>设备名称<input v-model="deviceForm.name" placeholder="如 POS 一体机 #3" /></label>
          <label>设备编号<input v-model="deviceForm.code" placeholder="如 POS-GM-004" /></label>
          <label>
            在线状态
            <select v-model="deviceForm.status">
              <option value="ONLINE">在线</option>
              <option value="OFFLINE">离线</option>
              <option value="DISABLED">停用</option>
            </select>
          </label>
        </div>
        <div class="modal-actions">
          <button type="button" class="btn" @click="deviceModalOpen = false">取消</button>
          <button type="button" class="btn primary" :disabled="modalSaving" @click="submitDeviceForm">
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
  createAdminDevice,
  createAdminStore,
  createAdminStoreMember,
  deleteAdminDevice,
  deleteAdminStore,
  deleteAdminStoreMember,
  fetchAdminDeviceEvents,
  fetchAdminDevices,
  fetchAdminStoreDetail,
  fetchAdminStoreMembers,
  fetchAdminStores,
  updateAdminDevice,
  updateAdminDeviceStatus,
  updateAdminStore,
  updateAdminStoreMember,
  type AdminDeviceItem,
  type AdminDevicePayload,
  type AdminStoreDetail,
  type AdminStoreItem,
  type AdminStoreMemberItem,
  type AdminStorePayload,
  type AdminTerminalEvent,
} from '@/api/adminStoreTerminal'

type TabKey = 'store' | 'device'

const PAGE_SIZE = 10
const MEMBER_PAGE_SIZE = 5

const canStores = computed(() => can('store:info:list'))
const canDevices = computed(() => can('device:view'))
const canStoreMembers = computed(() => can('org:store:member:view'))
const canStoreEdit = computed(() => can('store:info:edit'))
const canMemberEdit = computed(() => can('org:store:member:edit'))
const canDeviceEdit = computed(() => can('device:info:update'))

const activeTab = ref<TabKey>('store')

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

function storeTypeLabel(value?: string | null): string {
  if (value === 'DIRECT') return '直营'
  if (value === 'FRANCHISE') return '加盟'
  return value || '—'
}

function storeStatusLabel(value?: string | null): string {
  if (value === 'OPEN') return '营业中'
  if (value === 'CLOSED') return '已关店'
  if (value === 'SUSPENDED') return '暂停营业'
  return value || '—'
}

function storeStatusClass(value?: string | null): string {
  if (value === 'OPEN') return 'success'
  if (value === 'CLOSED' || value === 'SUSPENDED') return 'muted'
  return 'muted'
}

function deviceTypeLabel(value?: string | null): string {
  if (value === 'POS') return '收银机（POS）'
  if (value === 'QRCODE') return '收款码'
  if (value === 'TABLET' || value === 'PAD') return '平板'
  if (value === 'PRINTER') return '打印机'
  return value || '—'
}

function deviceStatusLabel(value?: string | null): string {
  if (value === 'ONLINE') return '在线'
  if (value === 'OFFLINE') return '离线'
  if (value === 'DISABLED') return '停用'
  return value || '—'
}

function deviceStatusClass(value?: string | null): string {
  return value === 'ONLINE' ? 'success' : 'muted'
}

function roleLabel(value?: string | null): string {
  if (value === 'MANAGER') return '店长'
  if (value === 'CLERK') return '店员'
  return value || '—'
}

function eventTypeLabel(value?: string | null): string {
  if (value === 'ALERT') return '告警'
  if (value === 'STATUS_CHANGE') return '状态变化'
  if (value === 'HEARTBEAT_LOST') return '心跳丢失'
  return value || '—'
}

function levelClass(value?: string | null): string {
  if (value === 'WARN') return 'warning'
  if (value === 'ERROR') return 'danger'
  return 'muted'
}

// ---------------- 门店列表 ----------------
const storeFilters = reactive({ keyword: '', status: '' })
const storePage = ref(1)
const storeTotal = ref(0)
const stores = ref<AdminStoreItem[]>([])
const storeLoading = ref(false)
const storeError = ref('')
const storeTotalPages = computed(() => Math.max(1, Math.ceil(storeTotal.value / PAGE_SIZE)))

async function loadStores() {
  if (!canStores.value) return
  storeLoading.value = true
  storeError.value = ''
  try {
    const res = await fetchAdminStores({
      keyword: storeFilters.keyword,
      status: storeFilters.status,
      page: storePage.value,
      pageSize: PAGE_SIZE,
    })
    stores.value = res.list ?? []
    storeTotal.value = res.total ?? 0
  } catch (e) {
    stores.value = []
    storeTotal.value = 0
    storeError.value = errorText(e, '加载失败，请稍后重试')
  } finally {
    storeLoading.value = false
  }
}

function closeStoreDetail() {
  selectedStoreId.value = null
  selectedStore.value = null
  storeDetailLoading.value = false
  storeDetailError.value = ''
  members.value = []
  memberTotal.value = 0
  memberPage.value = 1
  memberError.value = ''
}

function applyStoreFilters() {
  storePage.value = 1
  closeStoreDetail()
  loadStores()
}

function resetStoreFilters() {
  storeFilters.keyword = ''
  storeFilters.status = ''
  applyStoreFilters()
}

function goStorePage(page: number) {
  if (page < 1 || page > storeTotalPages.value || page === storePage.value) return
  storePage.value = page
  loadStores()
}

// ---------------- 门店详情 + 成员 ----------------
const selectedStoreId = ref<string | null>(null)
const selectedStore = ref<AdminStoreDetail | null>(null)
const storeDetailLoading = ref(false)
const storeDetailError = ref('')

const members = ref<AdminStoreMemberItem[]>([])
const memberPage = ref(1)
const memberTotal = ref(0)
const memberLoading = ref(false)
const memberError = ref('')
const memberTotalPages = computed(() => Math.max(1, Math.ceil(memberTotal.value / MEMBER_PAGE_SIZE)))

async function loadStoreDetail(storeId: string) {
  storeDetailLoading.value = true
  storeDetailError.value = ''
  try {
    selectedStore.value = await fetchAdminStoreDetail(storeId)
    if (canStoreMembers.value && selectedStoreId.value === storeId) {
      await loadMembers(storeId, 1)
    }
  } catch (e) {
    selectedStore.value = null
    storeDetailError.value = errorText(e, '门店详情加载失败')
  } finally {
    storeDetailLoading.value = false
  }
}

async function openStoreDetail(store: AdminStoreItem) {
  if (selectedStoreId.value === store.id && !storeDetailError.value && !storeDetailLoading.value) {
    closeStoreDetail()
    return
  }
  selectedStoreId.value = store.id
  selectedStore.value = null
  storeDetailError.value = ''
  members.value = []
  memberTotal.value = 0
  memberPage.value = 1
  memberError.value = ''
  await loadStoreDetail(store.id)
}

function retryStoreDetail() {
  const id = selectedStoreId.value
  if (!id) return
  loadStoreDetail(id)
}

async function loadMembers(storeId: string, page: number) {
  if (!canStoreMembers.value) return
  memberLoading.value = true
  memberError.value = ''
  try {
    const res = await fetchAdminStoreMembers(storeId, { page, pageSize: MEMBER_PAGE_SIZE })
    members.value = res.list ?? []
    memberTotal.value = res.total ?? 0
    memberPage.value = page
  } catch (e) {
    members.value = []
    memberTotal.value = 0
    memberError.value = errorText(e, '门店成员加载失败')
  } finally {
    memberLoading.value = false
  }
}

function goMemberPage(page: number) {
  if (page < 1 || page > memberTotalPages.value || page === memberPage.value || !selectedStore.value) return
  loadMembers(selectedStore.value.id, page)
}

// ---------------- 终端设备列表 ----------------
const deviceFilters = reactive({ keyword: '', type: '', status: '' })
const devicePage = ref(1)
const deviceTotal = ref(0)
const devices = ref<AdminDeviceItem[]>([])
const deviceLoading = ref(false)
const deviceError = ref('')
const deviceLoaded = ref(false)
const deviceTotalPages = computed(() => Math.max(1, Math.ceil(deviceTotal.value / PAGE_SIZE)))

async function loadDevices() {
  if (!canDevices.value) return
  deviceLoading.value = true
  deviceError.value = ''
  try {
    const res = await fetchAdminDevices({
      keyword: deviceFilters.keyword,
      type: deviceFilters.type,
      status: deviceFilters.status,
      page: devicePage.value,
      pageSize: PAGE_SIZE,
    })
    devices.value = res.list ?? []
    deviceTotal.value = res.total ?? 0
    deviceLoaded.value = true
  } catch (e) {
    devices.value = []
    deviceTotal.value = 0
    deviceError.value = errorText(e, '加载失败，请稍后重试')
  } finally {
    deviceLoading.value = false
  }
}

function applyDeviceFilters() {
  devicePage.value = 1
  closeDeviceEvents()
  loadDevices()
}

function resetDeviceFilters() {
  deviceFilters.keyword = ''
  deviceFilters.type = ''
  deviceFilters.status = ''
  applyDeviceFilters()
}

function goDevicePage(page: number) {
  if (page < 1 || page > deviceTotalPages.value || page === devicePage.value) return
  devicePage.value = page
  loadDevices()
}

// ---------------- 设备事件 ----------------
const selectedDevice = ref<AdminDeviceItem | null>(null)
const eventsList = ref<AdminTerminalEvent[]>([])
const eventsLoading = ref(false)
const eventsError = ref('')

function closeDeviceEvents() {
  selectedDevice.value = null
  eventsList.value = []
  eventsError.value = ''
}

async function loadDeviceEvents(device: AdminDeviceItem, force = false) {
  if (!canDevices.value) return
  if (!force && selectedDevice.value?.id === device.id && !eventsError.value && !eventsLoading.value) {
    closeDeviceEvents()
    return
  }
  selectedDevice.value = device
  eventsLoading.value = true
  eventsError.value = ''
  eventsList.value = []
  try {
    eventsList.value = await fetchAdminDeviceEvents(device.id)
  } catch (e) {
    eventsList.value = []
    eventsError.value = errorText(e, '设备事件加载失败')
  } finally {
    eventsLoading.value = false
  }
}

// ---------------- 写操作弹窗 ----------------
const modalSaving = ref(false)

// 门店弹窗
const storeModalOpen = ref(false)
const storeModalMode = ref<'create' | 'edit'>('create')
const storeEditingId = ref<string | null>(null)
const storeModalError = ref('')
const storeForm = reactive({
  code: '',
  name: '',
  type: 'DIRECT',
  status: 'OPEN',
  regionId: '',
  address: '',
})

function openStoreCreate() {
  storeModalMode.value = 'create'
  storeEditingId.value = null
  storeModalError.value = ''
  storeForm.code = ''
  storeForm.name = ''
  storeForm.type = 'DIRECT'
  storeForm.status = 'OPEN'
  storeForm.regionId = ''
  storeForm.address = ''
  storeModalOpen.value = true
}

function openStoreEdit(store: AdminStoreItem | AdminStoreDetail) {
  if (!canStoreEdit.value) return
  storeModalMode.value = 'edit'
  storeEditingId.value = store.id
  storeModalError.value = ''
  storeForm.code = store.code || ''
  storeForm.name = store.name || ''
  storeForm.type = store.type || 'DIRECT'
  storeForm.status = store.status || 'OPEN'
  storeForm.regionId = store.regionId || ''
  storeForm.address = store.address || ''
  storeModalOpen.value = true
}

async function submitStoreForm() {
  if (modalSaving.value) return
  const code = storeForm.code.trim()
  const name = storeForm.name.trim()
  if (!code) {
    storeModalError.value = '请填写门店编码'
    return
  }
  if (!name) {
    storeModalError.value = '请填写门店名称'
    return
  }
  const payload: AdminStorePayload = {
    code,
    name,
    type: storeForm.type,
    status: storeForm.status,
    regionId: storeForm.regionId.trim() || null,
    address: storeForm.address.trim() || null,
  }
  modalSaving.value = true
  storeModalError.value = ''
  try {
    if (storeModalMode.value === 'create') {
      const created = await createAdminStore(payload)
      ElMessage.success('门店已新增')
      storeModalOpen.value = false
      await loadStores()
      if (selectedStoreId.value === created.id) await loadStoreDetail(created.id)
    } else if (storeEditingId.value) {
      const updated = await updateAdminStore(storeEditingId.value, payload)
      ElMessage.success('门店已更新')
      storeModalOpen.value = false
      await loadStores()
      if (selectedStoreId.value === updated.id) await loadStoreDetail(updated.id)
    }
  } catch (e) {
    storeModalError.value = errorText(e, '保存门店失败')
  } finally {
    modalSaving.value = false
  }
}

async function handleDeleteStore(store: AdminStoreItem | AdminStoreDetail) {
  if (!canStoreEdit.value) return
  if (!window.confirm(`确认删除门店「${store.name}」？存在成员、订单、设备或商品关联时将无法删除。`)) {
    return
  }
  try {
    await deleteAdminStore(store.id)
    ElMessage.success('门店已删除')
    if (selectedStoreId.value === store.id) closeStoreDetail()
    await loadStores()
  } catch (e) {
    ElMessage.error(errorText(e, '删除门店失败'))
  }
}

// 门店成员弹窗
const memberModalOpen = ref(false)
const memberModalMode = ref<'create' | 'edit'>('create')
const memberEditingUserId = ref<string | null>(null)
const memberModalError = ref('')
const memberForm = reactive({
  realName: '',
  phone: '',
  inStoreRole: 'CLERK',
  status: 1,
})

function openMemberCreate() {
  if (!canMemberEdit.value || !selectedStoreId.value) return
  memberModalMode.value = 'create'
  memberEditingUserId.value = null
  memberModalError.value = ''
  memberForm.realName = ''
  memberForm.phone = ''
  memberForm.inStoreRole = 'CLERK'
  memberForm.status = 1
  memberModalOpen.value = true
}

function openMemberEdit(member: AdminStoreMemberItem) {
  if (!canMemberEdit.value) return
  memberModalMode.value = 'edit'
  memberEditingUserId.value = member.userId
  memberModalError.value = ''
  memberForm.realName = member.realName || ''
  memberForm.phone = member.phone || ''
  memberForm.inStoreRole = member.inStoreRole === 'MANAGER' ? 'MANAGER' : 'CLERK'
  memberForm.status = member.status === 1 ? 1 : 0
  memberModalOpen.value = true
}

async function submitMemberForm() {
  if (modalSaving.value) return
  const storeId = selectedStoreId.value
  if (!storeId) return
  memberModalError.value = ''
  if (memberModalMode.value === 'create') {
    const realName = memberForm.realName.trim()
    const phone = memberForm.phone.trim()
    if (!realName) {
      memberModalError.value = '请填写姓名'
      return
    }
    if (!phone) {
      memberModalError.value = '请填写手机号'
      return
    }
    modalSaving.value = true
    try {
      await createAdminStoreMember(storeId, {
        realName,
        phone,
        inStoreRole: memberForm.inStoreRole,
      })
      ElMessage.success('门店成员已新增，初始密码 123456')
      memberModalOpen.value = false
      await loadStoreDetail(storeId)
    } catch (e) {
      memberModalError.value = errorText(e, '新增成员失败')
    } finally {
      modalSaving.value = false
    }
    return
  }
  if (!memberEditingUserId.value) return
  modalSaving.value = true
  try {
    await updateAdminStoreMember(storeId, memberEditingUserId.value, {
      inStoreRole: memberForm.inStoreRole,
      status: memberForm.status,
    })
    ElMessage.success('成员信息已更新')
    memberModalOpen.value = false
    await loadStoreDetail(storeId)
  } catch (e) {
    memberModalError.value = errorText(e, '更新成员失败')
  } finally {
    modalSaving.value = false
  }
}

async function handleDeleteMember(member: AdminStoreMemberItem) {
  if (!canMemberEdit.value || !selectedStoreId.value) return
  const label = member.realName || member.userName || member.userId
  if (!window.confirm(`确认将「${label}」移出该门店？店长不可全部移除。`)) return
  try {
    await deleteAdminStoreMember(selectedStoreId.value, member.userId)
    ElMessage.success('成员已移除')
    await loadStoreDetail(selectedStoreId.value)
  } catch (e) {
    ElMessage.error(errorText(e, '移除成员失败'))
  }
}

// 设备弹窗
const deviceModalOpen = ref(false)
const deviceModalMode = ref<'create' | 'edit'>('create')
const deviceEditingId = ref<string | null>(null)
const deviceModalError = ref('')
const storeOptions = ref<AdminStoreItem[]>([])
const deviceForm = reactive({
  storeId: '',
  name: '',
  type: 'POS',
  code: '',
  status: 'OFFLINE',
})

async function ensureStoreOptions() {
  if (storeOptions.value.length) return
  try {
    const res = await fetchAdminStores({ page: 1, pageSize: 100 })
    storeOptions.value = res.list ?? []
  } catch {
    storeOptions.value = stores.value
  }
}

async function openDeviceCreate() {
  if (!canDeviceEdit.value) return
  await ensureStoreOptions()
  deviceModalMode.value = 'create'
  deviceEditingId.value = null
  deviceModalError.value = ''
  deviceForm.storeId = selectedStoreId.value || storeOptions.value[0]?.id || ''
  deviceForm.name = ''
  deviceForm.type = 'POS'
  deviceForm.code = ''
  deviceForm.status = 'OFFLINE'
  deviceModalOpen.value = true
}

async function openDeviceEdit(device: AdminDeviceItem) {
  if (!canDeviceEdit.value) return
  await ensureStoreOptions()
  deviceModalMode.value = 'edit'
  deviceEditingId.value = device.id
  deviceModalError.value = ''
  deviceForm.storeId = device.storeId || ''
  deviceForm.name = device.name || ''
  deviceForm.type = device.type === 'PAD' ? 'TABLET' : device.type || 'POS'
  deviceForm.code = device.code || ''
  deviceForm.status = device.status || 'OFFLINE'
  deviceModalOpen.value = true
}

async function submitDeviceForm() {
  if (modalSaving.value) return
  const storeId = deviceForm.storeId.trim()
  const name = deviceForm.name.trim()
  const code = deviceForm.code.trim()
  if (!storeId) {
    deviceModalError.value = '请选择所属门店'
    return
  }
  if (!name) {
    deviceModalError.value = '请填写设备名称'
    return
  }
  if (!code) {
    deviceModalError.value = '请填写设备编号'
    return
  }
  const payload: AdminDevicePayload = {
    storeId,
    name,
    type: deviceForm.type,
    code,
    status: deviceForm.status,
  }
  modalSaving.value = true
  deviceModalError.value = ''
  try {
    let saved: AdminDeviceItem
    if (deviceModalMode.value === 'create') {
      saved = await createAdminDevice(payload)
      ElMessage.success('设备已新增')
    } else if (deviceEditingId.value) {
      saved = await updateAdminDevice(deviceEditingId.value, payload)
      ElMessage.success('设备已更新')
    } else {
      return
    }
    deviceModalOpen.value = false
    await loadDevices()
    if (selectedDevice.value?.id === saved.id) {
      selectedDevice.value = saved
      await loadDeviceEvents(saved, true)
    }
  } catch (e) {
    deviceModalError.value = errorText(e, '保存设备失败')
  } finally {
    modalSaving.value = false
  }
}

async function toggleDeviceStatus(device: AdminDeviceItem) {
  if (!canDeviceEdit.value) return
  const target = device.status === 'ONLINE' ? 'OFFLINE' : 'ONLINE'
  try {
    const saved = await updateAdminDeviceStatus(device.id, target)
    ElMessage.success(target === 'ONLINE' ? '设备已上线' : '设备已下线')
    await loadDevices()
    if (selectedDevice.value?.id === saved.id) selectedDevice.value = saved
  } catch (e) {
    ElMessage.error(errorText(e, '状态切换失败'))
  }
}

async function handleDeleteDevice(device: AdminDeviceItem) {
  if (!canDeviceEdit.value) return
  if (!window.confirm(`确认删除设备「${device.name}」？其事件记录将一并删除。`)) return
  try {
    await deleteAdminDevice(device.id)
    ElMessage.success('设备已删除')
    if (selectedDevice.value?.id === device.id) closeDeviceEvents()
    await loadDevices()
  } catch (e) {
    ElMessage.error(errorText(e, '删除设备失败'))
  }
}

// ---------------- 页签 ----------------
function switchTab(tab: TabKey) {
  if (tab === 'store' && !canStores.value) return
  if (tab === 'device' && !canDevices.value) return
  activeTab.value = tab
  if (tab === 'device' && !deviceLoaded.value && !deviceLoading.value) {
    loadDevices()
  }
}

onMounted(() => {
  if (canStores.value) {
    loadStores()
  } else if (canDevices.value) {
    activeTab.value = 'device'
    loadDevices()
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
  grid-template-columns: repeat(4, minmax(0, 1fr));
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
.detail-grid dd.mono {
  font-family: 'SFMono-Regular', Consolas, monospace;
  font-size: 12px;
  color: var(--ink-soft);
}
.detail-grid dd.num {
  font-variant-numeric: tabular-nums;
}
.detail-grid dd.em {
  color: var(--cinnabar);
  font-weight: 600;
}
.members-block {
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px dashed var(--line);
}
.block-head {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 8px;
  font-family: var(--font-serif);
  font-size: 14px;
}
.block-head small {
  font-family: var(--font-sans);
  font-size: 11px;
  color: var(--ink-faint);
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
.table td.ellipsis {
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
}
.table td.wrap {
  white-space: normal;
  line-height: 1.5;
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
.tag.warning {
  color: var(--warning);
  border-color: rgba(192, 138, 46, 0.4);
  background: rgba(192, 138, 46, 0.08);
}
.tag.danger {
  color: var(--danger);
  border-color: rgba(178, 58, 46, 0.4);
  background: rgba(178, 58, 46, 0.07);
}
.tag.muted {
  color: var(--ink-faint);
  background: rgba(120, 105, 80, 0.06);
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
.head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.detail-head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}
.row-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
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
.block-add {
  margin-left: auto;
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
@media (max-width: 1100px) {
  .detail-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
