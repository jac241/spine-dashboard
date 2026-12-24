/** @type {import('tailwindcss').Config} */
const baseConfig = require('./tailwind.config.js');
const forms = require('@tailwindcss/forms');
const containerQueries = require('@tailwindcss/container-queries');

module.exports = {
  ...baseConfig,
  content: [
    './src/main/jte/**/*.jte',
    './src/main/resources/static/js/**/*.js',
  ],
  plugins: [forms, containerQueries],
};
