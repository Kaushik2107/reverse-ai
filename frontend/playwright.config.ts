import {defineConfig} from '@playwright/test';
export default defineConfig({testDir:'./e2e',timeout:60000,workers:1,retries:0,use:{baseURL:'http://127.0.0.1:3000',channel:'chromium',headless:true,trace:'off'}});
