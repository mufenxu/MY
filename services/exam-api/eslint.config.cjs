const js = require('@eslint/js');
const globals = require('globals');

module.exports = [
    {
        ignores: ['node_modules/**', 'public/vendor/**'],
    },
    js.configs.recommended,
    {
        files: ['src/**/*.js'],
        languageOptions: {
            ecmaVersion: 2022,
            sourceType: 'commonjs',
            globals: {
                ...globals.node,
            },
        },
        rules: {
            'no-unused-vars': ['warn', {
                argsIgnorePattern: '^(next|_)',
                caughtErrorsIgnorePattern: '^_',
            }],
            'no-console': 'off',
            semi: ['error', 'always'],
            quotes: ['error', 'single', { avoidEscape: true }],
            indent: ['error', 4, { SwitchCase: 1 }],
            eqeqeq: ['error', 'always'],
            'no-var': 'error',
            'prefer-const': 'warn',
            'no-throw-literal': 'error',
            'no-return-await': 'warn',
            'no-multiple-empty-lines': ['warn', { max: 2 }],
            'comma-dangle': ['warn', 'always-multiline'],
            'eol-last': ['error', 'always'],
            'linebreak-style': ['error', 'unix'],
        },
    },
];
