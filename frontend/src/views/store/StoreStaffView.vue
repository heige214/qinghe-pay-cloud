<template>
  <div>
    <div class="sv-head">
      <div>
        <h2 class="sv-title">本店店员</h2>
        <p class="sv-sub">查看本店店员名单与在岗状态、当班收银员；店长可开通账号、启用或停用店员，店员只读</p>
      </div>
      <div class="sv-actions">
        <button class="sv-btn primary" :disabled="!terminal.isManager" :title="terminal.isManager ? '' : '仅店长可新增店员'" @click="openAdd">＋ 给新店员开账号</button>
      </div>
    </div>

    <div v-if="!terminal.isManager" class="sv-notice">
      <span class="nt-tag">店员 · 只读</span>
      可查看本店全部店员名单（手机号已脱敏）；开账号、启用停用与设置当班收银员由店长操作，工资与排班不在此范围内。
    </div>

    <div class="sv-kpis">
      <div class="paper-card sv-kpi">
        <div class="sv-kpi-label">店员总数</div>
        <div class="sv-kpi-value">{{ visibleStaff.length }}</div>
        <div class="sv-kpi-hint">{{ terminal.isManager ? '含店长与已停用账号' : '本店全员（脱敏只读）' }}</div>
      </div>
      <div class="paper-card sv-kpi">
        <div class="sv-kpi-label">在岗人数</div>
        <div class="sv-kpi-value ok">{{ visibleStaff.filter(s => s.onDuty).length }}</div>
      </div>
      <div class="paper-card sv-kpi">
        <div class="sv-kpi-label">启用中</div>
        <div class="sv-kpi-value">{{ visibleStaff.filter(s => s.status === 'active').length }}</div>
      </div>
      <div class="paper-card sv-kpi">
        <div class="sv-kpi-label">当班收银员</div>
        <div class="sv-kpi-value" style="font-size: 18px">{{ terminal.currentShift.cashierName }}</div>
        <div class="sv-kpi-hint">每笔收银与交接对应到具体的人</div>
      </div>
    </div>

    <div class="paper-card sv-panel">
      <div class="sv-panel-title">店员名单 <small>账号初始密码 123456，手机号即登录账号</small></div>
      <div class="sv-table-wrap">
        <table class="sv-table">
          <thead>
            <tr><th>姓名</th><th>手机号{{ terminal.isManager ? "" : "（脱敏）" }}</th><th>身份</th><th>账号状态</th><th>在岗</th><th>班次</th><th>开通日期</th><th>操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="s in visibleStaff" :key="s.id">
              <td class="strong">{{ s.name }}</td>
              <td class="num">{{ s.phone }}</td>
              <td><span class="sv-tag" :class="s.level === 'manager' ? 'warn' : 'info'">{{ s.level === 'manager' ? '店长' : '店员' }}</span></td>
              <td><span class="sv-tag" :class="s.status === 'active' ? 'ok' : 'danger'">{{ s.status === 'active' ? '启用' : '已停用' }}</span></td>
              <td>
                <span class="sv-tag" :class="s.onDuty ? 'ok' : ''">{{ s.onDuty ? '在岗' : '休息' }}</span>
              </td>
              <td>{{ s.shift }}</td>
              <td class="muted num">{{ s.createdAt.slice(0, 10) }}</td>
              <td>
                <div class="row-actions">
                  <button
                    v-if="terminal.isManager && s.level !== 'manager' && s.status === 'active'"
                    class="sv-btn sm"
                    :disabled="!!terminal.currentShift.cashierId && !terminal.isCrossDayShift"
                    :title="!terminal.currentShift.cashierId ? '设为当班并开启新班次' : terminal.isCrossDayShift ? `存在跨日未交班班次（${terminal.currentShift.cashierName}），点击将自动归档原班次并开启今日新班次` : s.id === terminal.currentShift.cashierId ? '当前已是当班收银员' : `当前班次（${terminal.currentShift.cashierName}）尚未交班，需先由当班收银员确认交班`"
                    @click="onSetDuty(s)"
                  >{{ terminal.isCrossDayShift ? '重新开班' : s.id === terminal.currentShift.cashierId ? '当班中' : '设为当班' }}</button>
                  <button
                    v-if="terminal.isManager && s.level !== 'manager'"
                    class="sv-btn sm"
                    :class="{ danger: s.status === 'active' }"
                    :disabled="s.id === terminal.currentShift.cashierId"
                    :title="s.id === terminal.currentShift.cashierId ? '当班收银员不可停用，请先确认交班' : ''"
                    @click="onToggle(s)"
                  >{{ s.status === 'active' ? '停用' : '启用' }}</button>
                  <span v-if="!terminal.isManager" class="muted">只读</span>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <div v-if="!visibleStaff.length" class="sv-empty">暂无店员记录</div>
    </div>

    <div class="sv-notice" style="background: rgba(17, 94, 89, 0.05)">
      <span class="nt-tag" style="color: #115e59; border-color: #115e59">边界</span>
      仅管理本店收银账号；工资、排班不在范围内，完整人事与角色设置由超级管理员在「组织与系统」中维护。
    </div>

    <StoreModal v-model="addVisible" title="给新店员开账号">
      <div class="sv-form-row">
        <label>姓名</label>
        <input v-model="addForm.name" class="sv-input" placeholder="请输入店员姓名" />
      </div>
      <div class="sv-form-row">
        <label>手机号</label>
        <input v-model="addForm.phone" class="sv-input" placeholder="用于登录的手机号" />
      </div>
      <p v-if="formError" class="sv-error">{{ formError }}</p>
      <p class="sv-hint">
        开通后该店员可用手机号登录门店终端，初始密码 <strong>123456</strong>。
        账号默认「启用 / 休息」，可由店长设为当班收银员或停用。
      </p>
      <template #footer>
        <button class="sv-btn" @click="addVisible = false">取消</button>
        <button class="sv-btn primary" :disabled="submitting" @click="onAdd">
          {{ submitting ? '开通中…' : '确认开通' }}
        </button>
      </template>
    </StoreModal>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import StoreModal from '@/components/store/StoreModal.vue'
import { toast } from '@/composables/useToast'
import { registerStaff } from '@/api/staff'
import { useStoreTerminal } from '@/stores/storeTerminal'
import type { StoreStaff } from '@/types/store'

const terminal = useStoreTerminal()

/** 店长与店员都看本店全员（店员视图手机号已由后端脱敏、仅只读） */
const visibleStaff = computed(() => terminal.staff)

const addVisible = ref(false)
const formError = ref('')
const submitting = ref(false)
const addForm = ref({ name: '', phone: '' })

function openAdd() {
  if (!terminal.isManager) { toast('仅店长可新增店员账号', true); return }
  addForm.value = { name: '', phone: '' }
  formError.value = ''
  addVisible.value = true
}
async function onAdd() {
  if (submitting.value) return
  const name = addForm.value.name.trim()
  const phone = addForm.value.phone.trim()
  if (!name) { formError.value = '请填写店员姓名'; return }
  if (!/^1[3-9]\d{9}$/.test(phone)) { formError.value = '请输入正确的 11 位手机号'; return }
  submitting.value = true
  formError.value = ''
  try {
    await registerStaff({ name, phone })
    await terminal.refreshAll()
    addVisible.value = false
    toast('店员账号已开通，初始密码 123456')
  } catch (e) {
    formError.value = e instanceof Error ? e.message : '开通失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
async function onToggle(s: StoreStaff) {
  const r = await terminal.toggleStaff(s.id)
  toast(r.message, !r.ok)
}
async function onSetDuty(s: StoreStaff) {
  const r = await terminal.setOnDuty(s.id)
  toast(r.message, !r.ok)
}
</script>
