<script setup>
import { computed, reactive, ref } from 'vue';
import { modes, permissionLabels } from './platform';

const props = defineProps({ service: Object, account: Object, accounts: Array, facilities: Array, opening: Object, pending: Boolean });
const emit = defineEmits(['open', 'enter', 'navigate', 'reload']);
const template = props.service.template;
const shared = template.mode === 'SHARED';
const semi = template.mode === 'SEMI_PRIVATE';
const confirming = ref(false);
const accepted = ref(false);
const name = ref(`${template.name}空间`.slice(0, 70));
const choice = ref(props.facilities[0]?.id || '');
const selected = computed(() => props.facilities.find(f => f.id === choice.value));
const candidates = props.accounts.filter(a => semi && template.collaborators.includes(a.id) && a.org === props.service.org);
const permissions = reactive(Object.fromEntries(candidates.map(a => [a.id, 'NONE'])));
function submit() {
  if (!confirming.value) {
    confirming.value = true;
    return;
  }
  if (accepted.value) emit('open', { name: name.value, facilityId: shared ? null : choice.value,
    accepted: true, version: props.service.version, permissions: { ...permissions } });
}
</script>

<template>
  <section class="panel panel-pad order-card">
    <h2>{{ opening ? '本机构已开通' : '开通服务空间' }}</h2>
    <p class="muted">{{ modes[template.mode].detail }}</p>
    <p v-if="account.role !== 'CUSTOMER'" class="muted">切换到客户账号即可开通。</p>
    <button v-else-if="opening?.status === 'ACTIVE'" class="button primary full" :disabled="pending" @click="emit('enter', opening.spaceId)">进入空间</button>
    <p v-else-if="opening?.status === 'RESTRICTED'">你尚未获得权限，请联系本机构空间负责人添加成员。</p>
    <div v-else-if="opening?.status === 'PAUSED'"><p>空间已停用，仅负责人可恢复。</p>
      <button class="text-button" @click="emit('navigate', 'spaces')">查看我的空间</button></div>
    <div v-else-if="!shared && !facilities.length"><p>本机构暂无可用设施，请先申请或联系管理员恢复。</p>
      <button class="button primary" @click="emit('navigate', 'facilities')">前往设施管理</button></div>
    <form v-else @submit.prevent="submit">
      <fieldset :disabled="pending" class="opening-fields">
        <div class="order-steps"><strong :class="{ current: !confirming }">1　配置空间</strong><strong :class="{ current: confirming }">2　确认开通</strong></div>
        <template v-if="!confirming">
          <label>空间名称<input v-model.trim="name" maxlength="70" required /></label>
          <p v-if="shared" class="config-note">由{{ service.provider }}提供共享设施，服务商人员无法进入该空间。</p>
          <template v-else>
            <label>客户设施区<select v-model="choice" required><option v-for="f in facilities" :key="f.id" :value="f.id">{{ f.name }}</option></select></label>
            <p class="config-note">{{ account.orgName }} · {{ selected?.runtime }} · {{ selected?.storage }}</p>
            <button type="button" class="text-button" @click="emit('navigate', 'facilities')">管理或申请设施区</button>
          </template>
          <div v-if="semi" class="grant-options"><h3>服务商协作权限</h3>
            <p class="muted">仅你授权的候选人可以进入。开通后可在「成员与角色」中撤销。</p>
            <p v-if="!candidates.length">本服务没有指定候选人。</p>
            <label v-for="a in candidates" :key="a.id">{{ a.name }} · {{ a.orgName }}
              <select v-model="permissions[a.id]" :aria-label="`${a.name}的协作权限`">
                <option value="NONE">不授权</option><option value="READER">只读</option><option v-if="template.providerMayWrite" value="EDITOR">可编辑</option>
              </select>
            </label>
          </div>
          <button class="button primary full" type="submit" :disabled="pending || !name">下一步，确认配置</button>
        </template>
        <template v-else>
          <dl class="facts">
            <dt>空间名称</dt><dd>{{ name }}</dd><dt>负责人</dt><dd>{{ account.name }} · {{ account.orgName }}</dd>
            <dt>服务模式</dt><dd>{{ modes[template.mode].label }} · 模板 V{{ service.version }}</dd>
            <dt>设施归属</dt><dd>{{ shared ? service.provider : account.orgName }}</dd>
            <dt>设施区</dt><dd>{{ shared ? '服务商共享设施' : selected?.name }}</dd>
            <template v-for="a in candidates" :key="a.id"><dt>{{ a.name }}</dt><dd>{{ permissionLabels[permissions[a.id]] }}</dd></template>
            <template v-if="!candidates.length"><dt>服务商访问</dt><dd>无权限</dd></template>
          </dl>
          <label class="check"><input v-model="accepted" type="checkbox" required />我已阅读并同意服务协议，确认以上配置和权限</label>
          <button class="button primary full" type="submit" :disabled="pending || !accepted">确认开通</button>
          <button type="button" class="text-button" :disabled="pending" @click="confirming = accepted = false">返回修改</button>
        </template>
        <button type="button" class="text-button full" :disabled="pending" @click="emit('reload')">重新载入服务配置</button>
      </fieldset>
    </form>
  </section>
</template>
