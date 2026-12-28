<script setup>
defineProps({ members: Array, task: Object });
</script>

<template>
  <div class="task-fields">
    <label>负责人<select v-model="task.assignee">
      <option value="">暂不分配</option>
      <option v-for="person in members" :key="person.account.id" :value="person.account.id">{{ person.account.name }}</option>
    </select></label>
    <label>截止日期<input v-model="task.dueDate" type="date" max="9999-12-31" /></label>
    <label>优先级<select v-model="task.priority">
      <option value="HIGH">高</option><option value="NORMAL">普通</option><option value="LOW">低</option>
    </select></label>
  </div>
</template>
