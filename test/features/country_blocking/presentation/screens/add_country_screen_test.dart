import 'package:country_blocker/core/providers.dart';
import 'package:country_blocker/features/country_blocking/data/datasources/country_blocking_local_data_source_impl.dart';
import 'package:country_blocker/features/country_blocking/presentation/screens/add_country_screen.dart';
import 'package:country_blocker/l10n/app_localizations.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  // CallMatcher.kt tells custom rules from countries by this marker. Without
  // it, custom local prefixes silently stop blocking on Android.
  testWidgets('saves a custom rule with the marker the native side expects', (
    tester,
  ) async {
    // Arrange
    SharedPreferences.setMockInitialValues({});
    final preferences = await SharedPreferences.getInstance();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [sharedPreferencesProvider.overrideWithValue(preferences)],
        child: const MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: AddCountryScreen(),
        ),
      ),
    );
    await tester.pumpAndSettle();

    // Act
    await tester.tap(find.text('Custom Code'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField).first, '24');
    await tester.ensureVisible(find.byType(ElevatedButton));
    await tester.tap(find.byType(ElevatedButton));
    await tester.pump();

    // Assert
    final nativeBlocklist = preferences.getString(
      CountryBlockingLocalDataSourceImpl.kBlockedCountriesSimpleKey,
    );
    expect(nativeBlocklist, contains('"isoCode":"UNKNOWN"'));
    expect(nativeBlocklist, contains('"phoneCode":"24"'));
  });
}
