<script setup>
import { computed, reactive, ref } from 'vue';
import Popconfirm from 'ant-design-vue/es/popconfirm';
import { dateText } from './platform';

const props = defineProps({ account: Object, records: Array, pending: Boolean });
const emit = defineEmits(['apply', 'review']);
const admin = computed(() => props.account.role === 'ADMIN');
const customer = computed(() => props.account.role === 'CUSTOMER');
const states = { PENDING: '待审核', ACTIVE: '可用', DISABLED: '已停用', REJECTED: '已驳回' };
const colors = { PENDING: 'pending', ACTIVE: 'published', DISABLED: 'paused', REJECTED: 'rejected' };
const filter = ref('');
const visible = computed(() => props.records.filter(r => !filter.value || r.record.state === filter.value)
  .sort((a, b) => Number(b.record.state === 'PENDING') - Number(a.record.state === 'PENDING')));
const applying = ref(false);
const name = ref('');
const purpose = ref('');
const notes = reactive({});
function submit() {
  emit('apply', { name: name.value, purpose: purpose.value }, () => {
    name.value = purpose.value = filter.value = '';
    applying.value = false;
  });
}
function review(id, action) {
  emit('review', id, { action, note: notes[id] || '' });
}
</script>

<template>
  <div class="page-heading row between">
    <div><h1>设施管理</h1><p>设施区提供应用运行环境和存储。这里的节点和存储均为本地模拟资源。</p></div>
    <button v-if="customer && !applying" class="button primary" @click="applying = true">申请设施区</button>
  </div>
  <form v-if="customer && applying" class="panel panel-pad facility-card" @submit.prevent="submit">
    <h2>为{{ account.orgName }}申请设施区</h2>
    <p class="muted">平台管理员批准后，本机构可以使用该设施开通半私有和全私有空间。</p>
    <div class="form-grid">
      <label>设施区名称<input v-model.trim="name" required maxlength="70" placeholder="例如北辰验收区" /></label>
      <label>申请用途<input v-model.trim="purpose" required maxlength="300" placeholder="说明使用场景和目的" /></label>
    </div>
    <div class="row"><button class="button primary" :disabled="pending || !name || !purpose">提交申请</button>
      <button type="button" class="button" :disabled="pending" @click="applying = false">取消</button></div>
  </form>
  <div class="segmented filters" aria-label="按设施状态筛选">
    <button :class="{ active: !filter }" @click="filter = ''">全部设施</button>
    <button v-for="(label, state) in states" :key="state" :class="{ active: filter === state }" @click="filter = state">
      {{ label }} · {{ records.filter(item => item.record.state === state).length }}
    </button>
  </div>
  <section v-for="{ record, spaces } in visible" :key="record.facility.id" class="panel panel-pad facility-card">
    <div class="row between"><h2>{{ record.facility.name }}</h2><span class="pill" :class="colors[record.state]">{{ states[record.state] }}</span></div>
    <dl class="facts">
      <dt>所属机构</dt><dd>{{ record.orgName }}</dd>
      <dt>设施来源</dt><dd>{{ record.applicant ? `机构申请 · ${record.applicant} · ${dateText(record.createdAt)}` : '本地演示预置' }}</dd>
      <template v-if="record.purpose"><dt>申请用途</dt><dd>{{ record.purpose }}</dd></template>
      <template v-if="record.note"><dt>审核意见</dt><dd>{{ record.note }}</dd></template>
      <template v-if="['ACTIVE', 'DISABLED'].includes(record.state)">
        <dt>运行节点</dt><dd>{{ record.facility.runtime }}</dd><dt>存储</dt><dd>{{ record.facility.storage }}</dd>
        <template v-if="customer"><dt>关联空间</dt><dd>{{ spaces.join('、') || '暂无你可见的空间' }}</dd></template>
      </template>
    </dl>
    <p v-if="record.state === 'DISABLED'" class="muted">暂停新开通，已绑定的空间可以继续使用。</p>
    <template v-if="admin">
      <template v-if="record.state === 'PENDING'">
        <label>审核意见<input v-model.trim="notes[record.facility.id]" maxlength="300" placeholder="驳回时请说明原因" /></label>
        <div class="row">
          <button class="button primary" :disabled="pending" @click="review(record.facility.id, 'APPROVE')">批准申请</button>
          <button class="button danger" :disabled="pending || !notes[record.facility.id]" @click="review(record.facility.id, 'REJECT')">驳回申请</button>
        </div>
      </template>
      <Popconfirm v-else-if="record.state === 'ACTIVE'" title="停用后将暂停新开通，已有空间不受影响。" ok-text="确认停用" cancel-text="取消" @confirm="review(record.facility.id, 'DISABLE')">
        <button class="text-button danger" :disabled="pending">停用设施</button>
      </Popconfirm>
      <button v-else-if="record.state === 'DISABLED'" class="text-button" :disabled="pending" @click="review(record.facility.id, 'ENABLE')">恢复设施</button>
    </template>
  </section>
  <div v-if="!visible.length" class="panel empty">当前没有符合条件的设施。</div>
</template>
