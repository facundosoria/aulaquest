import eslint from '@eslint/js';
import tseslint from 'typescript-eslint';
import angular from 'angular-eslint';
import prettier from 'eslint-config-prettier';

export default tseslint.config(
  {
    files: ['**/*.ts'],
    extends: [
      eslint.configs.recommended,
      ...tseslint.configs.recommendedTypeChecked,
      ...tseslint.configs.stylisticTypeChecked,
      ...angular.configs.tsRecommended,
      prettier,
    ],
    languageOptions: {
      parserOptions: {
        projectService: true,
        tsconfigRootDir: import.meta.dirname,
      },
    },
    processor: angular.processInlineTemplates,
    rules: {
      'no-console': 'error',
      '@angular-eslint/prefer-on-push-component-change-detection': 'error',
      '@angular-eslint/prefer-signals': 'warn',
      '@typescript-eslint/explicit-function-return-type': 'warn',
      '@typescript-eslint/unbound-method': ['error', { ignoreStatic: true }],
      '@typescript-eslint/no-unused-vars': [
        'error',
        { argsIgnorePattern: '^_', varsIgnorePattern: '^_' },
      ],
    },
  },
  {
    // The translation library stays behind the I18nPort adapter (see core/i18n).
    files: ['**/*.ts'],
    ignores: ['src/app/core/i18n/**'],
    rules: {
      'no-restricted-imports': [
        'error',
        {
          patterns: [
            {
              group: ['@jsverse/transloco', '@jsverse/transloco/*'],
              message:
                'Do not import Transloco directly. Use I18nPort or the t pipe from core/i18n so the library stays swappable.',
            },
          ],
        },
      ],
    },
  },
  {
    // AGENTS.md FORBIDDEN rules that used to be prose only. Each one is enforced here.
    files: ['**/*.ts'],
    ignores: ['**/*.spec.ts'],
    rules: {
      '@angular-eslint/prefer-inject': 'error', // #5 no constructor DI
      '@angular-eslint/prefer-standalone': 'error', // #2 no NgModule-declared components
      'no-restricted-syntax': [
        'error',
        {
          selector: "Decorator[expression.callee.name='NgModule']",
          message: 'FORBIDDEN #2: NgModule is not allowed. Use standalone components (AGENTS.md).',
        },
        {
          selector:
            'Decorator[expression.callee.name=/^(Input|Output|ViewChild|ViewChildren|ContentChild|ContentChildren)$/]',
          message:
            'FORBIDDEN #4: use input()/output()/model()/viewChild()/viewChildren()/contentChild() instead of decorators.',
        },
        {
          selector:
            'PropertyDefinition[readonly!=true][value.callee.name=/^(signal|computed|linkedSignal|input|output|model|viewChild|viewChildren|contentChild|contentChildren)$/]',
          message:
            'FORBIDDEN #6: signal/computed/input/output properties must be declared readonly.',
        },
        {
          selector:
            'PropertyDefinition[readonly!=true][value.callee.object.name=/^(input|model|viewChild|viewChildren|contentChild|contentChildren)$/]',
          message:
            'FORBIDDEN #6: signal/computed/input/output properties must be declared readonly.',
        },
        {
          selector: "ImportDeclaration[source.value='zone.js']",
          message: 'FORBIDDEN #8: the app is zoneless. Do not import zone.js.',
        },
        // The one reviewed exception (a data-less flag, `fu-session-hint`) lives in
        // TokenStoreService.writeSessionHint() as an eslint-disable-next-line that states the reason.
        // The second selector closes the hole where a constant hides the key from the first one.
        {
          selector:
            "CallExpression[callee.object.name='localStorage'][callee.property.name='setItem'][arguments.0.value=/token|role|jwt|session|secret/i]",
          message:
            'FORBIDDEN #10: never keep auth tokens or roles in localStorage (use the gateway session cookie).',
        },
        {
          selector:
            "CallExpression[callee.object.name='localStorage'][callee.property.name='setItem'][arguments.0.name=/token|role|jwt|session|secret/i]",
          message:
            'FORBIDDEN #10: never keep auth tokens or roles in localStorage (use the gateway session cookie).',
        },
        {
          selector: 'Literal[value=/localhost|127\\.0\\.0\\.1|0\\.0\\.0\\.0/]',
          message:
            'FORBIDDEN #1: do not hardcode hosts/ports. Use environment.apiUrl (see PROXY.md).',
        },
        {
          selector: 'TemplateElement[value.raw=/localhost|127\\.0\\.0\\.1|0\\.0\\.0\\.0/]',
          message:
            'FORBIDDEN #1: do not hardcode hosts/ports. Use environment.apiUrl (see PROXY.md).',
        },
      ],
    },
  },
  {
    files: ['**/*.spec.ts'],
    rules: {
      '@typescript-eslint/no-floating-promises': 'off',
      '@typescript-eslint/unbound-method': 'off',
    },
  },
  {
    files: ['**/*.html'],
    extends: [
      ...angular.configs.templateRecommended,
      ...angular.configs.templateAccessibility,
      prettier,
    ],
    rules: {
      '@angular-eslint/template/prefer-control-flow': 'error',
    },
  },
);
