<script setup lang="ts">
import { inject } from 'vue'
import {worldKey} from './world'
const world=inject(worldKey)!
import {libraryKey,snapshotKey} from './cards'
const snapshot=inject(snapshotKey,undefined)
const library=inject(libraryKey)!
import { browserKey,fragments } from './rules'
defineProps<{text?:string}>()
const open=inject(browserKey)!
</script>

<template>
  <template v-for="(part,index) in fragments(text||'')" :key="index">
    <button class="reference" type="button" v-if="part.rule" @click="open(part.rule,undefined,true)">{{part.label}}</button>
    <button class="reference" type="button" v-else-if="part.card" @click="library({card:part.card,snapshot:snapshot?.(part.card)})">{{part.label}}</button>
    <button class="reference" type="button" v-else-if="part.world" @click="world({id:part.world.id,version:part.world.revision})">{{part.label}}</button>
    <template v-else>{{part.label}}</template>
  </template>
</template>

<style scoped>
.reference{display:inline;color:var(--green);text-decoration:underline;text-underline-offset:3px;padding:0;border:0;background:none}
</style>
