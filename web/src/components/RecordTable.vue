<script setup>
defineProps({
  columns: { type: Array, required: true },
  rows: { type: Array, required: true },
  label: { type: String, required: true },
  empty: { type: String, required: true },
});
</script>

<template>
  <div v-if="rows.length" class="table-wrap" tabindex="0" role="region" :aria-label="label">
    <table>
      <thead><tr><th v-for="column in columns" :key="column.key" scope="col">{{ column.label }}</th></tr></thead>
      <tbody>
        <tr v-for="row in rows" :key="row.id">
          <td v-for="(column, index) in columns" :key="column.key" :class="{ 'table-title': !index }" :data-label="column.label">
            <slot :name="column.key" :row="row">{{ row[column.key] }}</slot>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
  <p v-else class="empty">{{ empty }}</p>
</template>
